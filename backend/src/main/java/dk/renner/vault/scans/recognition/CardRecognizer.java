package dk.renner.vault.scans.recognition;

import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

import static dk.renner.vault.scans.recognition.OpenCv.distance;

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

    /** How well a name must be read to count as a second opinion. */
    static final double NAME_READ = 0.9;
    /** With its name read, a card this well found in the picture is worth showing as "check". */
    static final int READ_MAYBE = 25;
    /** Names read in the picture: this many, each with at most this many printings. */
    static final int NAMES = 4, PRINTINGS_PER_NAME = 40;
    static final int SCANS_AT_ONCE = 2;
    /** Shortlisted cards are checked this many at a time (half the cores: two scans may run at once). */
    static final int WORKERS = Math.max(1, Runtime.getRuntime().availableProcessors() / 2);

    private final CardEmbedder embedder;
    private final EmbeddingIndex index;
    private final ReferenceCards cards;
    private final ReferenceImages images;
    private final CardCorners corners;
    private final TextReader text;
    private final Semaphore scans = new Semaphore(SCANS_AT_ONCE);
    private final ExecutorService pool = Executors.newFixedThreadPool(WORKERS * SCANS_AT_ONCE,
            Thread.ofPlatform().name("card-check-", 0).daemon().factory());
    /** Every card name, read from the database at the first scan that needs it. */
    private volatile CardNameMatch names;
    private volatile long lastUse;

    public CardRecognizer(CardEmbedder embedder, EmbeddingIndex index, ReferenceCards cards, ReferenceImages images,
                          CardCorners corners, TextReader text) {
        this.embedder = embedder;
        this.index = index;
        this.cards = cards;
        this.images = images;
        this.corners = corners;
        this.text = text;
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

        /** Nothing was looked up. */
        static Result none(Verdict why, int indexed, long millis) {
            return new Result(why, null, List.of(), List.of(), indexed, millis);
        }

        Result as(Verdict v) {
            return new Result(v, best, printings, others, indexed, millis, printingRead);
        }

        Result took(long millis) {
            return new Result(verdict, best, printings, others, indexed, millis, printingRead);
        }
    }

    /** When the last frame was checked; the index build waits while scanning is going on. */
    public long lastUse() {
        return lastUse;
    }

    /** Whether the corner model sees a card, and its score (a logit; see CardCorners.CARD_SCORE). */
    public record Probe(boolean card, float score) {}

    /** Just the "is there a card" check of {@link #recognize}, for a small frame the phone sends first. */
    public Probe probe(byte[] image) throws IOException, InterruptedException {
        lastUse = System.currentTimeMillis();
        Mat frame = OpenCv.decode(image);
        var found = corners.find(frame);
        frame.release();
        return found == null ? new Probe(false, Float.NEGATIVE_INFINITY) : new Probe(found.isCard(), found.score());
    }

    /** @param force check for a card even when the corner model sees none (the user pressed Capture now) */
    public Result recognize(byte[] image, Guide guide, boolean force) throws IOException, InterruptedException {
        lastUse = System.currentTimeMillis();
        long start = System.nanoTime();
        int indexed = index.size();
        if (indexed == 0) return Result.none(Verdict.NO_INDEX, 0, 0);
        scans.acquire();
        try {
            var result = recognize(image, guide == null ? Guide.CENTRE : guide, force, indexed);
            return result.took((System.nanoTime() - start) / 1_000_000);
        } finally {
            scans.release();
            lastUse = System.currentTimeMillis();
        }
    }

    private Result recognize(byte[] image, Guide guide, boolean force, int indexed) throws IOException, InterruptedException {
        var t = new Steps();
        Mat frame = OpenCv.fit(OpenCv.decode(image), MAX_SIDE);
        t.step("decode");

        // 0. is there a card at all? (the scanner sends frames whenever the picture holds still)
        var found = corners.find(frame);
        boolean card = found != null && found.isCard();
        t.step("corners");
        if (!card && !force) {
            t.log("no card");
            return Result.none(Verdict.NO_CARD, indexed, 0);
        }

        // 1. shortlist from the guide crop, a slightly larger one, and wherever the corner model sees a card
        //    (it may be held in a hand, further away or off to one side)
        Mat aroundGuide = crop(frame, guide.grow(0.1));
        var crops = new ArrayList<Mat>(List.of(crop(frame, guide), aroundGuide));
        Point[] quad = card ? found.quad() : null;
        if (quad != null) crops.add(CardCorners.flatten(frame, quad));
        float[][] fingerprints = embedder.embed(crops);
        t.step("embed");
        var similarity = new LinkedHashMap<String, Float>();
        for (float[] f : fingerprints)
            for (var hit : index.nearest(f, SHORTLIST_PER_CROP)) similarity.merge(hit.printingId(), hit.score(), Math::max);
        t.step("nearest");
        var shortlist = cards.find(similarity.keySet());
        images.prefetch(shortlist.values());
        t.step("shortlist");

        // 2. check each with SIFT on the area around the guide (and the card, if found elsewhere)
        Guide area = guide.grow(0.25);
        var photo = Photo.of(frame, quad == null ? area : union(area, quad, frame));
        t.step("sift photo");
        var checked = checkAll(shortlist.values(), photo, similarity);
        t.step("check cards");
        sortBest(checked);
        var result = decide(checked, indexed, 0);
        t.step("decide");
        // 2b. not sure: glare on a foil can hide the art from the fingerprint, but the name is often still
        //     readable. Read it, and check those cards too; the picture check still decides.
        if (result.verdict() != Verdict.SURE) {
            var read = byName(aroundGuide, shortlist.keySet());
            t.step("read name");
            if (!read.cards().isEmpty()) {
                images.prefetch(read.cards().values());
                read.cards().keySet().forEach(k -> similarity.putIfAbsent(k, 0f));
                checked.addAll(checkAll(read.cards().values(), photo, similarity));
                sortBest(checked);
                t.step("check named");
            }
            result = decide(checked, indexed, 0, read.names());
        }
        photo.features().descriptors().release();
        // 3. same art in several printings: the collector line tells them apart
        if (result.best() != null && !result.printings().isEmpty() && result.best().corners() != null) {
            result = pickPrinting(result, frame);
            t.step("collector line");
        }
        t.log(result.verdict() + ", " + shortlist.size() + " candidates");
        return result;
    }

    /**
     * The part of the frame that is checked: {@code area} of it (in the frame's pixels), scaled down to
     * {@code region} ({@code scale} frame pixels each), with its keypoints.
     */
    private record Photo(Mat frame, Rect area, Mat region, double scale, SiftVerifier.Features features) {
        static Photo of(Mat frame, Guide g) {
            Rect area = OpenCv.fraction(frame, g.x(), g.y(), g.w(), g.h());
            Mat region = OpenCv.fit(new Mat(frame, area), QUERY_SIDE);
            return new Photo(frame, area, region, (double) area.width / region.width(), new SiftVerifier().query(region));
        }

        /** Corners found in {@code region}, as fractions of the whole frame: x, y, x, y, ... */
        double[] inFrame(Point[] corners) {
            var out = new double[corners.length * 2];
            for (int i = 0; i < corners.length; i++) {
                out[i * 2] = (corners[i].x * scale + area.x) / frame.width();
                out[i * 2 + 1] = (corners[i].y * scale + area.y) / frame.height();
            }
            return out;
        }
    }

    private static void sortBest(List<Candidate> checked) {
        checked.sort(Comparator.comparingInt(Candidate::inliers).reversed()
                .thenComparing(Comparator.comparingDouble(Candidate::similarity).reversed()));
    }

    /** Checks the cards with SIFT, a few at a time; each worker has its own SIFT + matcher (neither is thread-safe). */
    private List<Candidate> checkAll(Collection<ReferenceCards.Card> cardsToCheck, Photo photo, Map<String, Float> similarity)
            throws InterruptedException {
        var list = List.copyOf(cardsToCheck);
        int workers = Math.min(WORKERS, list.size());
        var futures = new ArrayList<Future<List<Candidate>>>();
        for (int w = 0; w < workers; w++) {
            int first = w;
            futures.add(pool.submit(() -> {
                var sift = new SiftVerifier();
                var out = new ArrayList<Candidate>();
                for (int i = first; i < list.size(); i += workers) out.add(check(sift, list.get(i), photo, similarity));
                return out;
            }));
        }
        var checked = new ArrayList<Candidate>();
        try {
            for (var f : futures) checked.addAll(f.get());
        } catch (ExecutionException e) {
            throw new IllegalStateException("Card check failed", e.getCause());
        }
        return checked;
    }

    /** Names read in the picture, and their printings that weren't shortlisted yet. */
    record Read(List<CardNameMatch.Hit> names, Map<String, ReferenceCards.Card> cards) {
        static final Read NOTHING = new Read(List.of(), Map.of());
    }

    /** The printings of the card names read in {@code area}, leaving out ones already shortlisted. */
    private Read byName(Mat area, Set<String> already) {
        try {
            var lines = text.read(area);
            var match = names;
            if (match == null) names = match = new CardNameMatch(cards.names());
            var hits = match.matchAll(lines.stream().filter(l -> l.confidence() >= 0.5f).map(TextReader.Line::text).toList(),
                    3, NAMES);
            log.info("Scan read {} -> {}", lines.stream().map(TextReader.Line::text).limit(6).toList(),
                    hits.stream().map(CardNameMatch.Hit::name).toList());
            if (hits.isEmpty()) return Read.NOTHING;
            var found = new LinkedHashMap<>(cards.byNames(hits.stream().map(CardNameMatch.Hit::name).toList(), PRINTINGS_PER_NAME));
            found.keySet().removeAll(already);
            return new Read(hits, found);
        } catch (IOException | RuntimeException e) {
            // reading is extra help; without the models (no network yet) the scan goes on as before
            log.warn("Couldn't read the card name: {}", e.getMessage());
            return Read.NOTHING;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Read.NOTHING;
        }
    }

    /**
     * Pure: like {@link #decide(List, int, long)}, with the names read on the card as a second opinion. Two independent
     * signs that agree are trusted one step further: the best card's name read and the picture as good as "check" makes
     * it sure, a weak picture match with its name read makes it "check". A clear lead over every other card is still
     * needed, and the read name never brings in a card by itself: the picture has to find it too.
     */
    static Result decide(List<Candidate> checked, int indexed, long millis, List<CardNameMatch.Hit> names) {
        var r = decide(checked, indexed, millis);
        if (names.isEmpty()) return r;
        if (r.verdict() == Verdict.MAYBE && readAs(r.best(), names) && leads(r)) return r.as(Verdict.SURE);
        if (r.verdict() == Verdict.NONE) {
            var low = decide(checked, indexed, millis, READ_MAYBE);
            if (low.best() != null && readAs(low.best(), names) && leads(low)) return low.as(Verdict.MAYBE);
        }
        return r;
    }

    private static boolean readAs(Candidate c, List<CardNameMatch.Hit> names) {
        return names.stream().anyMatch(h -> h.score() >= NAME_READ
                && (h.name().equals(c.card().name()) || h.name().equals(c.card().flavorName())));
    }

    private static boolean leads(Result r) {
        return leads(r.best(), r.others());
    }

    /** Whether it scored clearly more than every other card (printings of the same card don't count). */
    private static boolean leads(Candidate best, List<Candidate> others) {
        int rival = others.stream().filter(c -> !sameCard(c, best)).mapToInt(Candidate::inliers).max().orElse(0);
        return best.inliers() >= rival * LEAD;
    }

    /** Pure: turns checked candidates (best first) into the answer. */
    static Result decide(List<Candidate> checked, int indexed, long millis) {
        return decide(checked, indexed, millis, MAYBE);
    }

    private static Result decide(List<Candidate> checked, int indexed, long millis, int least) {
        if (checked.isEmpty() || checked.getFirst().inliers() < least)
            return new Result(Verdict.NONE, null, List.of(),
                    checked.stream().filter(c -> c.inliers() > 0).limit(6).toList(), indexed, millis);
        var best = checked.getFirst();
        var printings = new ArrayList<Candidate>();
        var others = new ArrayList<Candidate>();
        var seen = new HashSet<String>(List.of(best.card().id()));
        for (var c : checked.subList(1, checked.size())) {
            if (!seen.add(c.card().id())) continue; // the other face of a printing already listed
            if (sameCard(c, best) && c.inliers() >= best.inliers() * SAME_ART) printings.add(c);
            else if (c.inliers() > 0) others.add(c);
        }
        // sure needs a clear lead over every other card too (a wrong card once scored 60 next to a right one at 124)
        var verdict = best.inliers() >= SURE && leads(best, others) ? Verdict.SURE : Verdict.MAYBE;
        return new Result(verdict, best, printings, others.stream().limit(6).toList(), indexed, millis);
    }

    static boolean sameCard(Candidate a, Candidate b) {
        var x = a.card();
        var y = b.card();
        return x.oracleId() != null ? x.oracleId().equals(y.oracleId()) : x.name().equals(y.name());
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
        double top = distance(q[0], q[1]), right = distance(q[1], q[2]), bottom = distance(q[2], q[3]), left = distance(q[3], q[0]);
        if (ratio(top, bottom) > 2 || ratio(left, right) > 2) return false;
        double aspect = ((top + bottom) / 2) / ((left + right) / 2); // a card is 63 / 88 = 0.72
        return aspect > 0.72 / 3 && aspect < 0.72 * 3;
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
    private Candidate check(SiftVerifier sift, ReferenceCards.Card c, Photo photo, Map<String, Float> similarity) {
        var reference = images.features(c, sift);
        var m = reference == null ? SiftVerifier.Match.NONE : sift.match(reference, photo.features());
        // matches that don't make a card-shaped outline are chance (an empty table "matching" a plain land)
        if (m.corners() != null && !plausibleCard(m.corners(), photo.region().width(), photo.region().height()))
            m = SiftVerifier.Match.NONE;
        return new Candidate(c, m.inliers(), similarity.get(c.key()), m.corners() == null ? null : photo.inFrame(m.corners()));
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
        for (var g : group) refs.add(images.read(g.card()));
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

    private static Mat crop(Mat frame, Guide g) {
        return new Mat(frame, OpenCv.fraction(frame, g.x(), g.y(), g.w(), g.h()));
    }

    /** Time per step of one scan, summed when a step repeats; logged so slow steps show up in the backend window. */
    private static final class Steps {
        private final Map<String, Long> ms = new LinkedHashMap<>();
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
