package dk.renner.vault.scans.recognition;

import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;

/**
 * Does the photo show the stamp of a promo (planeswalker symbol, prerelease date, serial number)? The stamp is the only
 * thing that tells such a card from the regular one, so it's looked for where the two Scryfall images differ most.
 * <p>
 * Limits, measured on 148 pairs from the user's scans of regular cards: a regular card's lead was never below -0.07, and
 * 0.03 or more in 95 of 100. Photos with a stamp drawn in mostly came out below -0.18. No real stamped card has been
 * scanned yet, so a stamp that's seen changes the suggestion but is still asked about.
 */
final class StampCheck {
    /** The regular card must match the spot better than the stamped one by this much to be taken without asking. */
    static final double NO_STAMP = 0.03;
    /** The stamped card must match it better by this much to be suggested. */
    static final double STAMP = 0.10;
    /** Stamps sit on the lower half of the art and the type line (on a 488 x 680 card). */
    private static final Rect WHERE = new Rect(30, 200, 428, 200);
    private static final int SIZE = 56, EDGE = 12;

    /** NO_STAMP: it's the regular card. STAMP: most likely this promo. UNSURE: can't tell (glare, blur, no picture). */
    enum Answer { NO_STAMP, STAMP, UNSURE }

    /** @param stamped the promo whose stamp was seen, as its place in the list; -1 unless the answer is STAMP */
    record Seen(Answer answer, int stamped) {}

    private StampCheck() {}

    /** Compares the flattened photo with the regular card's image and each stamped copy's (null: couldn't be had). */
    static Seen check(Mat flatPhoto, Mat regular, List<Mat> stamped) {
        var leads = new ArrayList<Double>();
        for (Mat s : stamped) leads.add(regular == null || s == null ? null : lead(flatPhoto, regular, s));
        return decide(leads);
    }

    /** Pure: the answer for how far the regular card leads each stamped copy (null: couldn't be compared). */
    static Seen decide(List<Double> leads) {
        int seen = -1;
        boolean unsure = false;
        for (int i = 0; i < leads.size(); i++) {
            Double lead = leads.get(i);
            if (lead == null || lead < NO_STAMP) unsure = true;
            if (lead != null && lead <= -STAMP && (seen < 0 || lead < leads.get(seen))) seen = i;
        }
        if (seen >= 0) return new Seen(Answer.STAMP, seen);
        return new Seen(unsure ? Answer.UNSURE : Answer.NO_STAMP, -1);
    }

    /** How much better the regular card matches the photo than the stamped one, at the stamp. */
    static double lead(Mat flatPhoto, Mat regular, Mat stamped) {
        double[] s = CollectorLine.scores(flatPhoto, List.of(regular, stamped), spot(regular, stamped));
        return s[0] - s[1];
    }

    /** The square around the place where the two images differ most. */
    static Rect spot(Mat regular, Mat stamped) {
        Mat difference = new Mat();
        Core.absdiff(CollectorLine.sized(regular), CollectorLine.sized(stamped), difference);
        var channels = new ArrayList<Mat>();
        Core.split(difference, channels);
        Mat most = channels.getFirst();
        for (Mat c : channels) Core.max(most, c, most);
        Imgproc.GaussianBlur(most, most, new Size(0, 0), 6);
        var at = Core.minMaxLoc(new Mat(most, WHERE)).maxLoc;
        int x = Math.clamp((int) at.x + WHERE.x - SIZE / 2, EDGE, SiftVerifier.REF_W - EDGE - SIZE);
        return new Rect(x, (int) at.y + WHERE.y - SIZE / 2, SIZE, SIZE);
    }
}
