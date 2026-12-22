package dk.renner.vault.scans.recognition;

import dk.renner.vault.scans.recognition.CardRecognizer.Candidate;
import dk.renner.vault.scans.recognition.CardRecognizer.Result;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.IntStream;

/**
 * The precise last step of a scan: which version of the card is it? The picture check can't tell versions with the same
 * art apart, so they're treated as one group until here.
 * <ol>
 *   <li>Stamped promos are put with the regular card they're a copy of ({@link ReferenceCards#regular}): art and small
 *       print are the same, so neither the picture check nor the collector line can choose between them.</li>
 *   <li>Between the versions left, the collector line decides ({@link CollectorLine}).</li>
 *   <li>Is it a stamped copy of that one? {@link StampCheck} looks for the stamp.</li>
 * </ol>
 * What stays unclear is asked: {@code printingRead} is false and {@code printings} holds the other versions. The regular
 * card is the one suggested unless a stamp is seen, since that's what most cards are.
 */
@Component
class VersionPicker {
    private static final Logger log = LoggerFactory.getLogger(VersionPicker.class);

    private final ReferenceCards cards;
    private final ReferenceImages images;

    VersionPicker(ReferenceCards cards, ReferenceImages images) {
        this.cards = cards;
        this.images = images;
    }

    /** {@code r} with the version settled as far as the frame allows. */
    Result pick(Result r, Mat frame) throws InterruptedException {
        var versions = regularVersions(r);
        double[] corners = r.best().corners();
        Mat flat = corners == null ? null : CollectorLine.flatten(frame, inPixels(corners, frame));

        boolean lineClear = versions.size() == 1;
        if (!lineClear && flat != null) {
            images.prefetch(versions.stream().map(Candidate::card).toList());
            double[] s = CollectorLine.scores(flat, versions.stream().map(v -> images.read(v.card())).toList());
            var order = IntStream.range(0, s.length).boxed().sorted((a, b) -> Double.compare(s[b], s[a])).toList();
            lineClear = s[order.get(0)] - s[order.get(1)] >= CollectorLine.CLEAR_LEAD;
            versions = order.stream().map(versions::get).toList();
        }

        var best = versions.getFirst();
        var stamped = cards.stamped(best.card()).stream().map(c -> as(c, best)).toList();
        // the stamp is on the front: a photo of the back says nothing about it
        var seen = stamped.isEmpty() ? new StampCheck.Seen(StampCheck.Answer.NO_STAMP, -1)
                : flat == null || best.card().back() ? new StampCheck.Seen(StampCheck.Answer.UNSURE, -1)
                : lookForStamp(flat, best, stamped);

        var all = new ArrayList<>(versions);
        if (seen.answer() != StampCheck.Answer.NO_STAMP) all.addAll(1, stamped);
        if (seen.stamped() >= 0) all.addFirst(all.remove(1 + seen.stamped()));
        boolean settled = lineClear && seen.answer() == StampCheck.Answer.NO_STAMP;
        if (all.size() > 1) log.info("Scan version {}: {}, stamp {}", settled ? "settled" : "unclear",
                all.stream().map(v -> v.card().setCode() + " " + v.card().collectorNumber()).toList(), seen.answer());
        return new Result(r.verdict(), all.getFirst(), List.copyOf(all.subList(1, all.size())), r.others(), r.indexed(),
                r.millis(), settled && all.size() > 1);
    }

    private StampCheck.Seen lookForStamp(Mat flat, Candidate regular, List<Candidate> stamped) throws InterruptedException {
        var needed = new ArrayList<>(stamped.stream().map(Candidate::card).toList());
        needed.add(regular.card());
        images.prefetch(needed);
        return StampCheck.check(flat, images.read(regular.card()),
                stamped.stream().map(v -> images.read(v.card())).toList());
    }

    /** The winner and its same-art printings, best first, with stamped copies replaced by their regular card. */
    private List<Candidate> regularVersions(Result r) {
        var out = new LinkedHashMap<String, Candidate>();
        var group = new ArrayList<Candidate>();
        group.add(r.best());
        group.addAll(r.printings());
        for (var c : group) {
            var regular = cards.regular(c.card());
            out.putIfAbsent(regular.id(), as(regular, c));
        }
        return List.copyOf(out.values());
    }

    private static Candidate as(ReferenceCards.Card card, Candidate c) {
        return new Candidate(card, c.inliers(), c.similarity(), c.corners());
    }

    private static Point[] inPixels(double[] corners, Mat frame) {
        var quad = new Point[4];
        for (int i = 0; i < 4; i++) quad[i] = new Point(corners[i * 2] * frame.width(), corners[i * 2 + 1] * frame.height());
        return quad;
    }
}
