package dk.renner.vault.scans.recognition;

import org.opencv.calib3d.Calib3d;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.DMatch;
import org.opencv.core.KeyPoint;
import org.opencv.core.Mat;
import org.opencv.core.MatOfDMatch;
import org.opencv.core.MatOfKeyPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Size;
import org.opencv.features2d.DescriptorMatcher;
import org.opencv.features2d.SIFT;
import org.opencv.imgproc.CLAHE;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;

/**
 * Checks a candidate card against the camera frame: SIFT keypoints of the Scryfall image are matched to the frame's,
 * and RANSAC looks for one perspective transform that explains as many matches as possible. The number of matches
 * that fit ("inliers") is the score: in the experiment on real photos, wrong cards got at most ~50, right ones 67-381.
 * Works through sleeves and glare because only some of the card needs to match. Not thread-safe: one per request.
 */
public final class SiftVerifier {
    static final int REF_W = 488, REF_H = 680;
    /** Keypoints kept from a reference image. 1000 kept mostly the crisp text and frame, which a grainy dim photo
     *  smudges: right cards then scored 16-29. 2500 reaches into the art too: 150-250, wrong cards still ~10-30. */
    static final int REF_FEATURES = 2500;

    private final SIFT refSift = SIFT.create(REF_FEATURES);
    private final SIFT querySift = SIFT.create(6000);
    private final CLAHE clahe = Imgproc.createCLAHE(2.0, new Size(8, 8));
    /** Search structure over the photo's keypoints, built once per photo and reused for every card checked. */
    private DescriptorMatcher matcher;
    private Features trainedOn;

    /** Keypoints of one picture. */
    public record Features(Point[] points, Mat descriptors) {
        boolean empty() {
            return descriptors.empty() || points.length < 8;
        }
    }

    public Features query(Mat bgr) {
        return features(bgr, querySift);
    }

    /** A Scryfall image, scaled to the size the thresholds were found at. */
    public Features reference(Mat bgr) {
        Mat sized = new Mat();
        Imgproc.resize(bgr, sized, new Size(REF_W, REF_H), 0, 0, Imgproc.INTER_AREA);
        return features(sized, refSift);
    }

    private Features features(Mat bgr, SIFT sift) {
        Mat gray = new Mat();
        Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY);
        clahe.apply(gray, gray);
        var kp = new MatOfKeyPoint();
        Mat desc = new Mat();
        sift.detectAndCompute(gray, new Mat(), kp, desc);
        gray.release();
        KeyPoint[] k = kp.toArray();
        Point[] pts = new Point[k.length];
        for (int i = 0; i < k.length; i++) pts[i] = k[i].pt;
        if (desc.type() != CvType.CV_32F && !desc.empty()) desc.convertTo(desc, CvType.CV_32F);
        return new Features(pts, desc);
    }

    /** How well {@code ref} is found in {@code query}, and where its corners land (null when not found). */
    public record Match(int inliers, Point[] corners) {
        static final Match NONE = new Match(0, null);
    }

    public Match match(Features ref, Features query) {
        if (ref.empty() || query.empty()) return Match.NONE;
        if (trainedOn != query) {
            matcher = DescriptorMatcher.create(DescriptorMatcher.FLANNBASED);
            matcher.add(List.of(query.descriptors()));
            matcher.train();
            trainedOn = query;
        }
        var knn = new ArrayList<MatOfDMatch>();
        matcher.knnMatch(ref.descriptors(), knn, 2);
        var src = new ArrayList<Point>();
        var dst = new ArrayList<Point>();
        for (var m : knn) {
            DMatch[] d = m.toArray();
            if (d.length == 2 && d[0].distance < 0.8f * d[1].distance) {
                src.add(ref.points()[d[0].queryIdx]);
                dst.add(query.points()[d[0].trainIdx]);
            }
        }
        if (src.size() < 8) return Match.NONE;
        Mat mask = new Mat();
        Mat h = Calib3d.findHomography(new MatOfPoint2f(src.toArray(Point[]::new)), new MatOfPoint2f(dst.toArray(Point[]::new)),
                Calib3d.RANSAC, 6.0, mask);
        if (h.empty()) return Match.NONE;
        int inliers = Core.countNonZero(mask);
        var corners = new MatOfPoint2f(new Point(0, 0), new Point(REF_W, 0), new Point(REF_W, REF_H), new Point(0, REF_H));
        var out = new MatOfPoint2f();
        Core.perspectiveTransform(corners, out, h);
        return new Match(inliers, out.toArray());
    }
}
