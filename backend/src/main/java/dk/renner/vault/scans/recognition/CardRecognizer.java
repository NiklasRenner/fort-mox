package dk.renner.vault.scans.recognition;

import dk.renner.vault.images.ImageCache;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.imgcodecs.Imgcodecs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;

/**
 * Finds which printing a camera frame shows, in two steps (validated on real photos, see README "Card scanner"):
 * <ol>
 *   <li>Shortlist: fingerprint the part of the frame inside the on-screen guide (and a slightly larger crop) and take
 *       the closest printings from the {@link EmbeddingIndex}.</li>
 *   <li>Check: SIFT + RANSAC each shortlisted Scryfall image against the frame ({@link SiftVerifier}). The most
 *       inliers wins; the count says how sure we are.</li>
 * </ol>
 * Printings with the same art (reprints) look identical to both steps, so when several printings of the winning
 * card score close to it, they're all returned and the user picks.
 */
@Service
public class CardRecognizer {
    private static final Logger log = LoggerFactory.getLogger(CardRecognizer.class);
    /** Inliers from here on: sure. With 2500 reference keypoints (SiftVerifier), on the user's scans right cards
     *  scored 160-600 and wrong ones mostly under 60 (a lookalike frame once 177, which the LEAD rule catches). */
    public static final int SURE = 100;
    /** Below this: no card found. In between: probably, but check. */
    public static final int MAYBE = 50;
    /** Other printings of the winning card within this share of its score are offered as "which printing?". */
    static final double SAME_ART = 0.7;
    /** How many times the best different card the winner must score to be sure. */
    static final double LEAD = 1.5;
    static final int SHORTLIST_PER_CROP = 8;
    static final int MAX_SIDE = 1920, QUERY_SIDE = 1600;

    private final CardEmbedder embedder;
    private final EmbeddingIndex index;
    private final ReferenceCards cards;
    private final ImageCache images;
    private final CardCorners corners;
    private final Semaphore oneAtATime = new Semaphore(2);
    /** Shortlisted cards are checked this many at a time (half the cores: two scans may run at once). */
    static final int WORKERS = Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    private final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(WORKERS * 2,
            Thread.ofPlatform().name("card-check-", 0).daemon().factory());
    private final Map<String, SiftVerifier.Features> refCache = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, SiftVerifier.Features> e) {
            return size() > 120; // native memory is freed when the Mat is collected (another request may still use it)
        }
    };
    private volatile long lastUse;

    public CardRecognizer(CardEmbedder embedder, EmbeddingIndex index, ReferenceCards cards, ImageCache images,
                          CardCorners corners) {
        this.corners = corners;
        this.embedder = embedder;
        this.index = index;
        this.cards = cards;
        this.images = images;
    }

    /** The guide rectangle, as fractions of the frame. */
    public record Guide(double x, double y, double w, double h) {
        static final Guide CENTRE = new Guide(0.15, 0.15, 0.7, 0.7);

        Guide grow(double by) {
            return new Guide(x - w * by, y - h * by, w * (1 + 2 * by), h * (1 + 2 * by));
        }
    }

    /** NO_CARD: the corner model sees no card in the frame (checked first, in ~50 ms; nothing else is done). */
    public enum Verdict { SURE, MAYBE, NONE, NO_CARD, NO_INDEX }

    /** A checked candidate. {@code corners}: where the card's corners are in the frame, as fractions (null if unknown). */
    public record Candidate(ReferenceCards.Card card, int inliers, float similarity, double[] corners) {}

    /**
     * @param best        the winner, or null when nothing scored
     * @param printings   other printings of the winner that scored about as well (same art); empty when it's clear
     * @param others      the rest of the shortlist that scored anything, best first, for "not this card"
     * @param printingRead the collector number / set code corner settled which of the same-art printings it is
     */
    public record Result(Verdict verdict, Candidate best, List<Candidate> printings, List<Candidate> others,
                         int indexed, long millis, boolean printingRead) {
        Result(Verdict verdict, Candidate best, List<Candidate> printings, List<Candidate> others, int indexed, long millis) {
            this(verdict, best, printings, others, indexed, millis, false);
        }
    }

    /** When the last frame was checked; the index build waits while scanning is going on. */
    public long lastUse() {
        return lastUse;
    }

    /** @param force check for a card even when the corner model sees none (the user pressed Capture now) */
    public Result recognize(byte[] image, Guide guide, boolean force) throws IOException, InterruptedException {
        lastUse = System.currentTimeMillis();
        long t0 = System.nanoTime();
        int indexed = index.size();
        if (indexed == 0) return new Result(Verdict.NO_INDEX, null, List.of(), List.of(), 0, 0);
        oneAtATime.acquire();
        try {
            var t = new Steps();
            Mat frame = OpenCv.fit(OpenCv.decode(image), MAX_SIDE);
            t.step("decode");
            Guide g = guide == null ? Guide.CENTRE : guide;

            // 0. is there a card at all? (the scanner sends frames whenever the picture holds still)
            var found = corners.find(frame);
            boolean card = found != null && found.isCard();
            t.step("corners");
            if (!card && !force) {
                t.log("no card");
                return new Result(Verdict.NO_CARD, null, List.of(), List.of(), indexed, (System.nanoTime() - t0) / 1_000_000);
            }

            // 1. shortlist from the guide crop, a slightly larger one, and wherever the corner model sees a card
            //    (it may be held in a hand, further away or off to one side)
            var crops = new ArrayList<Mat>(List.of(crop(frame, g), crop(frame, g.grow(0.1))));
            Point[] quad = card ? found.quad() : null;
            if (quad != null) crops.add(CardCorners.flatten(frame, quad));
            float[][] z = embedder.embed(crops);
            t.step("embed");
            var sim = new LinkedHashMap<String, Float>();
            for (float[] q : z)
                for (var hit : index.nearest(q, SHORTLIST_PER_CROP)) sim.merge(hit.printingId(), hit.score(), Math::max);
            t.step("nearest");
            var shortlist = cards.find(sim.keySet());
            prefetch(shortlist.values());
            t.step("shortlist");

            // 2. check each with SIFT on the area around the guide (and the card, if found elsewhere)
            Guide area = g.grow(0.25);
            if (quad != null) area = union(area, quad, frame);
            Rect r = OpenCv.fraction(frame, area.x(), area.y(), area.w(), area.h());
            Mat region = OpenCv.fit(new Mat(frame, r), QUERY_SIDE);
            double scale = (double) r.width / region.width();
            var query = new SiftVerifier().query(region);
            t.step("sift photo");
            // each worker has its own SIFT + matcher (neither is thread-safe); the photo's keypoints are shared
            var list = List.copyOf(shortlist.values());
            int workers = Math.min(WORKERS, list.size());
            var futures = new ArrayList<java.util.concurrent.Future<List<Candidate>>>();
            for (int w = 0; w < workers; w++) {
                int first = w;
                futures.add(pool.submit(() -> {
                    var sift = new SiftVerifier();
                    var out = new ArrayList<Candidate>();
                    for (int i = first; i < list.size(); i += workers) out.add(check(sift, list.get(i), query, region, r, scale, frame, sim));
                    return out;
                }));
            }
            var checked = new ArrayList<Candidate>();
            try {
                for (var f : futures) checked.addAll(f.get());
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IllegalStateException("Card check failed", e.getCause());
            }
            t.step("check cards");
            query.descriptors().release();
            checked.sort(Comparator.comparingInt(Candidate::inliers).reversed()
                    .thenComparing(Comparator.comparingDouble(Candidate::similarity).reversed()));
            var result = decide(checked, indexed, 0);
            t.step("decide");
            // 3. same art in several printings: the collector line tells them apart
            if (result.best() != null && !result.printings().isEmpty() && result.best().corners() != null) {
                result = pickPrinting(result, frame);
                t.step("collector line");
            }
            result = new Result(result.verdict(), result.best(), result.printings(), result.others(), result.indexed(),
                    (System.nanoTime() - t0) / 1_000_000, result.printingRead());
            t.log(result.verdict() + ", " + shortlist.size() + " candidates");
            return result;
        } finally {
            oneAtATime.release();
            lastUse = System.currentTimeMillis();
        }
    }

    /** Pure: turns checked candidates (best first) into the answer. */
    static Result decide(List<Candidate> checked, int indexed, long millis) {
        if (checked.isEmpty() || checked.getFirst().inliers() < MAYBE)
            return new Result(Verdict.NONE, null, List.of(),
                    checked.stream().filter(c -> c.inliers() > 0).limit(6).toList(), indexed, millis);
        var best = checked.getFirst();
        var printings = new ArrayList<Candidate>();
        var others = new ArrayList<Candidate>();
        for (var c : checked.subList(1, checked.size())) {
            if (sameCard(c, best) && c.inliers() >= best.inliers() * SAME_ART) printings.add(c);
            else if (c.inliers() > 0) others.add(c);
        }
        // sure needs a clear lead over every other card too (a wrong card once scored 60 next to a right one at 124)
        int rival = others.stream().filter(c -> !sameCard(c, best)).mapToInt(Candidate::inliers).max().orElse(0);
        var verdict = best.inliers() >= SURE && best.inliers() >= rival * LEAD ? Verdict.SURE : Verdict.MAYBE;
        return new Result(verdict, best, printings, others.stream().limit(6).toList(), indexed, millis);
    }

    static boolean sameCard(Candidate a, Candidate b) {
        var x = a.card();
        var y = b.card();
        return x.oracleId() != null ? x.oracleId().equals(y.oracleId()) : x.name().equals(y.name());
    }

    /** Downloads the shortlist's Scryfall images in parallel (once; they're cached in data/images). */
    private void prefetch(java.util.Collection<ReferenceCards.Card> list) throws InterruptedException {
        try (var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            for (var c : list) {
                synchronized (refCache) {
                    if (refCache.containsKey(c.id())) continue;
                }
                pool.submit(() -> images.get(c.imageNormal()));
            }
        }
    }

    /**
     * Whether four projected corners can be a real card in the picture: a convex outline, not tiny, and not wildly
     * stretched (opposite sides within 2x of each other, sides within ~3x of a card's 63:88).
     */
    static boolean plausibleCard(Point[] q, int w, int h) {
        double sign = 0, area = 0;
        for (int i = 0; i < 4; i++) {
            Point a = q[i], b = q[(i + 1) % 4], c = q[(i + 2) % 4];
            double cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x);
            if (sign == 0) sign = Math.signum(cross);
            else if (Math.signum(cross) != sign) return false;
            area += a.x * b.y - b.x * a.y;
        }
        area = Math.abs(area) / 2;
        if (area < 0.02 * w * h) return false;
        double top = dist(q[0], q[1]), right = dist(q[1], q[2]), bottom = dist(q[2], q[3]), left = dist(q[3], q[0]);
        if (ratio(top, bottom) > 2 || ratio(left, right) > 2) return false;
        double aspect = ((top + bottom) / 2) / ((left + right) / 2); // a card is 63 / 88 = 0.72
        return aspect > 0.72 / 3 && aspect < 0.72 * 3;
    }

    private static double dist(Point a, Point b) {
        return Math.hypot(a.x - b.x, a.y - b.y);
    }

    private static double ratio(double a, double b) {
        return Math.max(a, b) / Math.max(1e-6, Math.min(a, b));
    }

    /** The smallest guide-shaped box holding {@code g} and the quad, as fractions of the frame. */
    static Guide union(Guide g, Point[] quad, Mat frame) {
        double x0 = g.x(), y0 = g.y(), x1 = g.x() + g.w(), y1 = g.y() + g.h();
        for (Point p : quad) {
            x0 = Math.min(x0, p.x / frame.width() - 0.03);
            y0 = Math.min(y0, p.y / frame.height() - 0.03);
            x1 = Math.max(x1, p.x / frame.width() + 0.03);
            y1 = Math.max(y1, p.y / frame.height() + 0.03);
        }
        return new Guide(x0, y0, x1 - x0, y1 - y0);
    }

    /** One shortlisted printing against the photo: SIFT matches that form a card-shaped outline. */
    private Candidate check(SiftVerifier sift, ReferenceCards.Card c, SiftVerifier.Features query, Mat region, Rect r,
                            double scale, Mat frame, java.util.Map<String, Float> sim) {
        var ref = reference(sift, c);
        var m = ref == null ? new SiftVerifier.Match(0, null) : sift.match(ref, query);
        // matches that don't make a card-shaped outline are chance (an empty table "matching" a plain land)
        if (m.corners() != null && !plausibleCard(m.corners(), region.width(), region.height()))
            m = new SiftVerifier.Match(0, null);
        double[] corners = null;
        if (m.corners() != null) {
            corners = new double[8];
            for (int i = 0; i < 4; i++) {
                Point p = m.corners()[i];
                corners[i * 2] = (p.x * scale + r.x) / frame.width();
                corners[i * 2 + 1] = (p.y * scale + r.y) / frame.height();
            }
        }
        return new Candidate(c, m.inliers(), sim.get(c.id()), corners);
    }

    /** Orders the winner and its same-art printings by how well their collector corner matches the photo's. */
    private Result pickPrinting(Result r, Mat frame) {
        var group = new ArrayList<Candidate>();
        group.add(r.best());
        group.addAll(r.printings());
        double[] c = r.best().corners();
        var quad = new Point[4];
        for (int i = 0; i < 4; i++) quad[i] = new Point(c[i * 2] * frame.width(), c[i * 2 + 1] * frame.height());
        var refs = new ArrayList<Mat>();
        for (var g : group) refs.add(referenceImage(g.card()));
        Mat flat = CollectorLine.flatten(frame, quad);
        double[] s = CollectorLine.scores(flat, refs);
        refs.forEach(m -> { if (m != null) m.release(); });
        var order = new ArrayList<Integer>();
        for (int i = 0; i < group.size(); i++) order.add(i);
        order.sort((a, b) -> Double.compare(s[b], s[a]));
        log.debug("Collector line: {}", order.stream().map(i -> group.get(i).card().setCode() + " "
                + group.get(i).card().collectorNumber() + " " + String.format("%.3f", s[i])).toList());
        boolean clear = s[order.get(0)] - s[order.get(1)] >= CollectorLine.CLEAR_LEAD;
        var best = group.get(order.get(0));
        var rest = order.subList(1, order.size()).stream().map(group::get).toList();
        return new Result(r.verdict(), best, rest, r.others(), r.indexed(), r.millis(), clear);
    }

    private Mat referenceImage(ReferenceCards.Card c) {
        try {
            Mat m = Imgcodecs.imread(images.get(c.imageNormal()).file().toString(), Imgcodecs.IMREAD_COLOR);
            return m.empty() ? null : m;
        } catch (Exception e) {
            log.warn("No reference image for {}: {}", c.id(), e.toString());
            return null;
        }
    }

    private static Mat crop(Mat frame, Guide g) {
        return new Mat(frame, OpenCv.fraction(frame, g.x(), g.y(), g.w(), g.h()));
    }

    private SiftVerifier.Features reference(SiftVerifier sift, ReferenceCards.Card c) {
        synchronized (refCache) {
            var f = refCache.get(c.id());
            if (f != null) return f;
        }
        try {
            var img = images.get(c.imageNormal());
            Mat m = Imgcodecs.imread(img.file().toString(), Imgcodecs.IMREAD_COLOR);
            if (m.empty()) return null;
            var f = sift.reference(m);
            m.release();
            synchronized (refCache) {
                refCache.put(c.id(), f);
            }
            return f;
        } catch (Exception e) {
            log.warn("No reference image for {}: {}", c.id(), e.toString());
            return null;
        }
    }


    /** Time per step of one scan, summed when a step repeats; logged so slow steps show up in the backend window. */
    private static final class Steps {
        private final java.util.Map<String, Long> ms = new LinkedHashMap<>();
        private final long start = System.nanoTime();
        private long last = start;

        void step(String name) {
            long now = System.nanoTime();
            ms.merge(name, now - last, Long::sum);
            last = now;
        }

        void log(String outcome) {
            var parts = new StringBuilder();
            ms.forEach((k, v) -> parts.append(", ").append(k).append(' ').append(v / 1_000_000));
            log.info("Scan {} ms ({}){}", (last - start) / 1_000_000, outcome, parts);
        }
    }
}
