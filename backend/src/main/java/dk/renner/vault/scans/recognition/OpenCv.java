package dk.renner.vault.scans.recognition;

import nu.pattern.OpenCV;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

/** Loads OpenCV's native library once (bundled in the openpnp jar for Windows, Linux and macOS) and small helpers. */
public final class OpenCv {
    private OpenCv() {}

    private static volatile boolean loaded;

    public static void load() {
        if (loaded) return;
        synchronized (OpenCv.class) {
            if (!loaded) {
                OpenCV.loadLocally();
                loaded = true;
            }
        }
    }

    /** Decodes a JPEG/PNG/WebP, turned upright by its EXIF orientation. Throws when it isn't an image. */
    public static Mat decode(byte[] bytes) {
        load();
        Mat m = Imgcodecs.imdecode(new MatOfByte(bytes), Imgcodecs.IMREAD_COLOR);
        if (m.empty()) throw new IllegalArgumentException("Not an image OpenCV can read");
        return m;
    }

    /** Scales so the longer side is at most {@code max} pixels (never up). */
    public static Mat fit(Mat m, int max) {
        int longest = Math.max(m.width(), m.height());
        if (longest <= max) return m;
        double s = (double) max / longest;
        Mat out = new Mat();
        Imgproc.resize(m, out, new Size(Math.round(m.width() * s), Math.round(m.height() * s)), 0, 0, Imgproc.INTER_AREA);
        return out;
    }

    /** A rectangle given as fractions of the image (x, y, width, height), clipped to the image. */
    public static Rect fraction(Mat m, double x, double y, double w, double h) {
        int x0 = clamp((int) Math.round(x * m.width()), 0, m.width() - 1);
        int y0 = clamp((int) Math.round(y * m.height()), 0, m.height() - 1);
        int x1 = clamp((int) Math.round((x + w) * m.width()), x0 + 1, m.width());
        int y1 = clamp((int) Math.round((y + h) * m.height()), y0 + 1, m.height());
        return new Rect(x0, y0, x1 - x0, y1 - y0);
    }

    /** The part of the picture inside {@code corners} (TL, TR, BR, BL), stretched to {@code width} x {@code height}. */
    static Mat flatten(Mat m, int width, int height, Point... corners) {
        return flatten(m, width, height, Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, corners);
    }

    static Mat flatten(Mat m, int width, int height, int interpolation, int border, Point... corners) {
        Mat transform = Imgproc.getPerspectiveTransform(new MatOfPoint2f(corners), new MatOfPoint2f(
                new Point(0, 0), new Point(width, 0), new Point(width, height), new Point(0, height)));
        Mat out = new Mat();
        Imgproc.warpPerspective(m, out, transform, new Size(width, height), interpolation, border);
        transform.release();
        return out;
    }

    static double distance(Point a, Point b) {
        return Math.hypot(a.x - b.x, a.y - b.y);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v)); // unlike Math.clamp, no error when hi < lo
    }
}
