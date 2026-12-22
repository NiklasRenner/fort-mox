package dk.renner.vault.scans.recognition;

import dk.renner.vault.catalog.ProductsRebuiltEvent;
import dk.renner.vault.shared.AppState;
import dk.renner.vault.shared.Http;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Builds the card index in the background: downloads each printing's Scryfall image, fingerprints it, appends it to
 * the {@link EmbeddingIndex} and forgets the image. ~100k printings take an hour or two on a desktop PC (download
 * plus model time); your own cards go first. It saves as it goes, so it can be paused, or the backend stopped,
 * at any time and it carries on from there. Once switched on it resumes on every start and picks up new printings
 * after a Scryfall update. It pauses while the scanner is being used, so scans stay quick.
 */
@Service
public class IndexBuilder {
    private static final Logger log = LoggerFactory.getLogger(IndexBuilder.class);
    static final String ENABLED_KEY = "scan.index.enabled";
    static final int BATCH = 16, DOWNLOADERS = 6;

    private final EmbeddingIndex index;
    private final CardEmbedder embedder;
    private final ReferenceCards cards;
    private final AppState state;
    private final CardRecognizer recognizer;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        var t = new Thread(r, "card-index");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private volatile Future<?> job;
    private volatile boolean stop;
    private volatile String phase = "Not started";
    private volatile String error;
    private volatile int todo, doneThisRun, failed;
    private volatile Instant runStarted;

    public IndexBuilder(EmbeddingIndex index, CardEmbedder embedder, ReferenceCards cards, AppState state,
                        CardRecognizer recognizer) {
        this.index = index;
        this.embedder = embedder;
        this.cards = cards;
        this.state = state;
        this.recognizer = recognizer;
    }

    public record Status(boolean enabled, boolean running, String phase, int indexed, int total, int failed,
                         Integer etaMinutes, String error) {}

    public Status status() {
        int indexed = index.size();
        int total = Math.max(cards.scannableCount(), indexed);
        Integer eta = null;
        if (running() && doneThisRun > 50 && runStarted != null) {
            double perSec = doneThisRun / (double) Math.max(1, Duration.between(runStarted, Instant.now()).toSeconds());
            eta = (int) Math.ceil(Math.max(0, todo - doneThisRun) / perSec / 60);
        }
        return new Status(enabled(), running(), phase, indexed, total, failed, eta, error);
    }

    public boolean enabled() {
        return state.get(ENABLED_KEY).map("true"::equals).orElse(false);
    }

    public boolean running() {
        var j = job;
        return j != null && !j.isDone();
    }

    /** Switches the build on (and keeps it on across restarts) and starts it if it isn't running. */
    public synchronized void start() {
        state.put(ENABLED_KEY, "true");
        if (running()) return;
        stop = false;
        error = null;
        job = worker.submit(this::run);
    }

    /** Stops after the current batch; what's done is kept. Stays off until started again. */
    public synchronized void pause() {
        state.put(ENABLED_KEY, "false");
        stop = true;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (enabled()) start();
    }

    /** New Scryfall data may bring new printings. */
    @EventListener(ProductsRebuiltEvent.class)
    public void onCatalogChanged() {
        if (enabled()) start();
    }

    private void run() {
        try {
            OpenCv.load();
            phase = "Downloading the recognition model (about 30 MB)…";
            embedder.embed(List.of(new Mat(CardEmbedder.H, CardEmbedder.W, CvType.CV_8UC3))); // loads it
            phase = "Listing printings…";
            var have = index.idSet();
            var list = new ArrayList<ReferenceCards.Todo>();
            for (var t : cards.indexOrder()) if (!have.contains(t.id())) list.add(t);
            todo = list.size();
            doneThisRun = 0;
            failed = 0;
            runStarted = Instant.now();
            log.info("Card index: {} printings to add ({} already in)", todo, have.size());
            try (var downloads = Executors.newFixedThreadPool(DOWNLOADERS)) {
                for (int b = 0; b < list.size() && !stop; b += BATCH) {
                    waitWhileScanning();
                    phase = "Adding printings to the card index…";
                    var part = list.subList(b, Math.min(list.size(), b + BATCH));
                    var futures = new ArrayList<Future<byte[]>>();
                    for (var t : part) futures.add(downloads.submit(() -> download(t.imageNormal())));
                    var ids = new ArrayList<String>();
                    var mats = new ArrayList<Mat>();
                    for (int i = 0; i < part.size(); i++) {
                        byte[] bytes = futures.get(i).get();
                        if (bytes == null) { failed++; continue; }
                        try {
                            mats.add(OpenCv.decode(bytes));
                            ids.add(part.get(i).id());
                        } catch (IllegalArgumentException e) {
                            failed++;
                        }
                    }
                    if (!mats.isEmpty()) index.add(ids, embedder.embed(mats));
                    mats.forEach(Mat::release);
                    doneThisRun += part.size();
                }
            }
            phase = stop ? "Paused" : "Up to date";
            log.info("Card index: {} ({} printings, {} failed downloads)", phase, index.size(), failed);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            phase = "Stopped";
        } catch (Exception e) {
            log.warn("Card index build failed", e);
            error = e.getMessage() == null ? e.toString() : e.getMessage();
            phase = "Stopped by an error";
        }
    }

    private void waitWhileScanning() throws InterruptedException {
        while (!stop && System.currentTimeMillis() - recognizer.lastUse() < 4000) {
            phase = "Paused while you scan…";
            Thread.sleep(500);
        }
    }

    private static byte[] download(String url) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return Http.getBytes(url);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (Exception e) {
                try {
                    Thread.sleep(1000L * (attempt + 1));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
        }
        return null;
    }
}
