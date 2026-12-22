package dk.renner.vault.catalog;

import dk.renner.vault.config.VaultProperties;
import dk.renner.vault.ingest.ImportResult;
import dk.renner.vault.ingest.IngestJobs;
import dk.renner.vault.prices.PriceRepository;
import dk.renner.vault.shared.Gzip;
import dk.renner.vault.shared.Http;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Replaces the old guide-dl.ps1: while the backend runs it downloads Cardmarket's price guide every few hours
 * (same-day duplicates are skipped by date), and refreshes Scryfall, its card tags and the Cardmarket product list weekly.
 * Downloaded price guides are kept gzipped in data/downloads/price-guides as the original source.
 * Turn off with vault.auto-download=false.
 */
@Component
public class BackgroundSync {
    private static final Logger log = LoggerFactory.getLogger(BackgroundSync.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private final VaultProperties props;
    private final IngestJobs ingest;
    private final ScryfallSync scryfall;
    private final PriceRepository prices;
    private final ScryfallTags tags;
    private volatile String lastMessage = "Not run yet";
    private volatile boolean running;

    public BackgroundSync(VaultProperties props, IngestJobs ingest, ScryfallSync scryfall, PriceRepository prices,
                          ScryfallTags tags) {
        this.props = props;
        this.ingest = ingest;
        this.scryfall = scryfall;
        this.prices = prices;
        this.tags = tags;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
            // After an upgrade that stores more Scryfall fields: re-read the file we already have
            if (scryfall.needsReimport()) {
                scryfall.downloadedFile().ifPresentOrElse(
                        file -> ingest.exclusive(() -> scryfall.importFile(file)),
                        () -> log.info("Scryfall data is from an older version; it is refreshed with the next download"));
            }
            if (props.autoDownload()) syncIfNeeded();
        });
    }

    @Scheduled(cron = "0 15 */4 * * *")
    public void scheduled() {
        if (props.autoDownload()) syncIfNeeded();
    }

    /** Each step is independent: a failing price download doesn't stop the Scryfall refresh and vice versa. */
    public synchronized void syncIfNeeded() {
        if (prices.latestDate().map(d -> d.isBefore(LocalDate.now())).orElse(true)) attempt("Price guide download", this::downloadPriceGuide);
        if (scryfall.isStale()) attempt("Catalog refresh", this::refreshCatalog);
        if (tags.isStale()) attempt("Card tag download", tags::refresh);
    }

    private interface Step {
        void run() throws Exception;
    }

    private void attempt(String what, Step step) {
        try {
            step.run();
        } catch (Exception e) {
            lastMessage = what + " failed: " + e.getMessage();
            log.warn("{} failed (will retry later): {}", what, e.toString());
        }
    }

    public synchronized ImportResult downloadPriceGuide() throws Exception {
        Path dir = props.downloadsDir().resolve("price-guides");
        Files.createDirectories(dir);
        String stamp = LocalDateTime.now().format(STAMP);
        Path raw = dir.resolve("cardmarket_guide_" + stamp + ".json");
        Http.download(props.priceGuideUrl(), raw);
        Path gz = dir.resolve(raw.getFileName() + ".gz");
        Gzip.compressAndReplace(raw, gz);
        ImportResult r = ingest.runNow(new IngestJobs.Item(gz, "downloads/price-guides/" + gz.getFileName(), false));
        if (r.status() == ImportResult.Status.DUPLICATE) Files.deleteIfExists(gz); // nothing new: don't keep a copy
        lastMessage = "Price guide: " + r.message();
        log.info("Price guide download: {}", r.message());
        return r;
    }

    /** Product list + Scryfall. */
    public synchronized void refreshCatalog() throws Exception {
        running = true;
        try {
            lastMessage = "Downloading Cardmarket product list";
            try {
                downloadProductCatalog();
            } catch (Exception e) {
                log.warn("Product list download failed, continuing with Scryfall: {}", e.toString());
            }
            lastMessage = "Downloading Scryfall card data";
            Path file = scryfall.download();
            lastMessage = "Importing Scryfall card data";
            int n = ingest.exclusive(() -> scryfall.importFile(file));
            lastMessage = "Scryfall (" + n + " printings) and product list refreshed " + LocalDateTime.now().withNano(0);
        } finally {
            running = false;
        }
    }

    public synchronized ImportResult downloadProductCatalog() throws Exception {
        Path target = props.downloadsDir().resolve("products_singles_1.json");
        Http.download(props.productCatalogUrl(), target);
        return ingest.runNow(new IngestJobs.Item(target, "downloads/products_singles_1.json", false));
    }

    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("autoDownload", props.autoDownload());
        m.put("running", running);
        m.put("lastMessage", lastMessage);
        m.put("scryfallSyncedAt", scryfall.lastSync().map(Object::toString).orElse(null));
        m.put("tagsSyncedAt", tags.lastSync().map(Object::toString).orElse(null));
        return m;
    }
}
