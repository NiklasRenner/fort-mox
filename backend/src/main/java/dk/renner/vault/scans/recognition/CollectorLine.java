package dk.renner.vault.scans.recognition;

import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.List;

/**
 * Tells same-art printings apart by the bottom-left corner of the card, where the collector number and set code are
 * printed ("R 0459 / MH3 • EN"). The image matcher can't: reprints share the art, so they all score alike.
 * <p>
 * The photo is flattened to the size of a Scryfall image using the card outline the matcher found, and that corner is
 * compared with the same corner of each candidate's Scryfall image: fine detail only (the text strokes), with a few
 * pixels of leeway for an outline that is slightly off. No OCR: the candidates' own images say what the text should
 * look like. On the first real scans this picked the printing the card shows in 9 of 9 cases where reprints competed.
 */
final class CollectorLine {
    /** Where the collector line is on a 488 x 680 card (modern frames; on older ones it's simply a corner to compare). */
    static final Rect AREA = new Rect(4, 622, 116, 40);
    /** How far the photo may be off, in pixels of the flattened card. */
    static final int LEEWAY = 8;
    /** The winner must lead the next printing by this much (correlation, 0..1) to be taken without asking. */
    static final double CLEAR_LEAD = 0.03;

    private CollectorLine() {}

    /** The photo flattened to the reference size, from the card's corners in the frame (pixels; TL, TR, BR, BL). */
    static Mat flatten(Mat frame, Point[] corners) {
        return OpenCv.flatten(frame, SiftVerifier.REF_W, SiftVerifier.REF_H, corners);
    }

    /** Similarity (about -1..1) of the flattened photo's collector corner to each reference image's, in order. */
    static double[] scores(Mat flatPhoto, List<Mat> references) {
        return scores(flatPhoto, references, AREA);
    }

    /** The same for any part of the card ({@link StampCheck} looks at the spot where a promo has its stamp). */
    static double[] scores(Mat flatPhoto, List<Mat> references, Rect area) {
        Mat photo = detail(flatPhoto);
        int x0 = Math.max(0, area.x - LEEWAY), y0 = Math.max(0, area.y - LEEWAY);
        int x1 = Math.min(photo.width(), area.x + area.width + LEEWAY), y1 = Math.min(photo.height(), area.y + area.height + LEEWAY);
        Mat search = new Mat(photo, new Rect(x0, y0, x1 - x0, y1 - y0));
        double[] out = new double[references.size()];
        for (int i = 0; i < out.length; i++) {
            Mat ref = references.get(i);
            if (ref == null || ref.empty()) {
                out[i] = -1;
                continue;
            }
            Mat template = new Mat(detail(sized(ref)), area);
            Mat result = new Mat();
            Imgproc.matchTemplate(search, template, result, Imgproc.TM_CCOEFF_NORMED);
            out[i] = Core.minMaxLoc(result).maxVal;
        }
        return out;
    }

    /** A Scryfall image at the size everything here is measured in (they usually are already). */
    static Mat sized(Mat reference) {
        Mat out = new Mat();
        Imgproc.resize(reference, out, new Size(SiftVerifier.REF_W, SiftVerifier.REF_H), 0, 0, Imgproc.INTER_AREA);
        return out;
    }

    /** Grey, minus its blurred self (keeps text strokes, drops lighting and colour), lightly smoothed against grain. */
    private static Mat detail(Mat bgr) {
        Mat gray = new Mat();
        Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY);
        gray.convertTo(gray, CvType.CV_32F);
        Mat low = new Mat();
        Imgproc.GaussianBlur(gray, low, new Size(0, 0), 3);
        Core.subtract(gray, low, gray);
        Imgproc.GaussianBlur(gray, gray, new Size(0, 0), 0.8);
        return gray;
    }
}
