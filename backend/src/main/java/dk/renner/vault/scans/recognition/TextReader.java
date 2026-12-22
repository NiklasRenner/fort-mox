package dk.renner.vault.scans.recognition;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.RotatedRect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static dk.renner.vault.scans.recognition.OpenCv.distance;

/**
 * Reads the lines of text in a picture with PaddleOCR's English models (see {@link ModelFiles.Model#TEXT}): a text
 * finder marks where text is, then each line is cut out, straightened and read. Used to read a card's name when the
 * picture alone didn't find it (glare on a foil hides the art from the fingerprint, but the name usually survives).
 * Pre- and post-processing follow PaddleOCR / RapidOCR's defaults for these models.
 */
@Component
public class TextReader implements AutoCloseable {
    /** the picture's shorter side is scaled up to at least this for the text finder */
    static final int DET_SIDE = 736;
    static final float DET_THRESH = 0.3f, BOX_THRESH = 0.5f, UNCLIP = 1.6f;
    static final int REC_H = 48, MAX_LINES = 40;
    private static final float[] MEAN = {0.485f, 0.456f, 0.406f};
    private static final float[] STD = {0.229f, 0.224f, 0.225f};

    /** A line of text, with how sure the reader is (0..1) and how tall the line is in the picture, in pixels. */
    public record Line(String text, float confidence, double height, double top) {}

    private final ModelFiles files;
    private volatile OrtSession det, rec;
    private String[] chars;

    public TextReader(ModelFiles files) {
        this.files = files;
    }

    private void open() throws IOException, InterruptedException, OrtException {
        if (rec != null) return;
        synchronized (this) {
            if (rec != null) return;
            var detPath = files.ensure(ModelFiles.Model.TEXT, 0);
            var recPath = files.ensure(ModelFiles.Model.TEXT, 1);
            det = Onnx.open(detPath);
            var r = Onnx.open(recPath);
            // the reader's alphabet is stored in the model: class 0 is "no character", then these, then a space
            String list = r.getMetadata().getCustomMetadata().get("character");
            if (list == null) throw new IOException("Text reader model has no character list");
            var cs = new ArrayList<String>();
            cs.add("");
            cs.addAll(List.of(list.split("\n")));
            cs.add(" ");
            chars = cs.toArray(String[]::new);
            rec = r;
        }
    }

    /** Every line of text found in {@code bgr}, top to bottom. */
    public List<Line> read(Mat bgr) throws IOException, InterruptedException {
        OpenCv.load();
        try {
            open();
            var boxes = find(bgr);
            var crops = new ArrayList<Mat>();
            for (var b : boxes) crops.add(straighten(bgr, b));
            var texts = recognise(crops);
            var out = new ArrayList<Line>();
            for (int i = 0; i < boxes.size(); i++) {
                var b = boxes.get(i);
                var t = texts.get(i);
                if (!t.text().isBlank()) out.add(new Line(t.text(), t.confidence(), Math.min(b.size.width, b.size.height), b.center.y));
                crops.get(i).release();
            }
            out.sort(Comparator.comparingDouble(Line::top));
            return out;
        } catch (OrtException e) {
            throw new IOException("Text reader failed: " + e.getMessage(), e);
        }
    }

    /** Where the text is: one rotated rectangle per line, in {@code bgr}'s pixels. */
    private List<RotatedRect> find(Mat bgr) throws OrtException {
        int h = bgr.rows(), w = bgr.cols();
        double ratio = Math.min(h, w) < DET_SIDE ? (double) DET_SIDE / Math.min(h, w) : 1;
        int rh = Math.max(32, (int) Math.round(h * ratio / 32) * 32), rw = Math.max(32, (int) Math.round(w * ratio / 32) * 32);
        Mat small = new Mat();
        Imgproc.resize(bgr, small, new Size(rw, rh));
        // channels as OpenCV has them (BGR) with ImageNet mean/std, as PaddleOCR's text finder expects
        byte[] px = new byte[rw * rh * 3];
        small.get(0, 0, px);
        small.release();
        int plane = rw * rh;
        float[] in = new float[3 * plane];
        for (int i = 0; i < plane; i++)
            for (int c = 0; c < 3; c++) in[c * plane + i] = ((px[i * 3 + c] & 0xff) / 255f - MEAN[c]) / STD[c];
        float[] prob;
        try (var t = OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(in), new long[]{1, 3, rh, rw});
             var r = det.run(Map.of(det.getInputNames().iterator().next(), t))) {
            float[][][][] o = (float[][][][]) r.get(0).getValue();
            prob = new float[plane];
            for (int y = 0; y < rh; y++) System.arraycopy(o[0][0][y], 0, prob, y * rw, rw);
        }
        Mat map = new Mat(rh, rw, CvType.CV_32F);
        map.put(0, 0, prob);
        Mat bits = new Mat();
        Imgproc.threshold(map, bits, DET_THRESH, 255, Imgproc.THRESH_BINARY);
        bits.convertTo(bits, CvType.CV_8U);
        Imgproc.dilate(bits, bits, Mat.ones(2, 2, CvType.CV_8U));
        var contours = new ArrayList<MatOfPoint>();
        Imgproc.findContours(bits, contours, new Mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE);
        bits.release();
        var out = new ArrayList<RotatedRect>();
        double sx = (double) w / rw, sy = (double) h / rh;
        for (var c : contours) {
            var rect = Imgproc.minAreaRect(new MatOfPoint2f(c.toArray()));
            c.release();
            if (Math.min(rect.size.width, rect.size.height) < 3) continue;
            if (score(map, rect) < BOX_THRESH) continue;
            // grow the box (PaddleOCR's "unclip"): the finder marks only the middle of each line
            double area = rect.size.width * rect.size.height, perimeter = 2 * (rect.size.width + rect.size.height);
            double d = area * UNCLIP / perimeter;
            var grown = new Size(rect.size.width + 2 * d, rect.size.height + 2 * d);
            if (Math.min(grown.width, grown.height) < 5) continue;
            // back to the picture's pixels (the scale may differ a little per axis; lines are near-horizontal)
            out.add(new RotatedRect(new Point(rect.center.x * sx, rect.center.y * sy),
                    scaled(grown, rect.angle, sx, sy), rect.angle));
        }
        map.release();
        out.sort(Comparator.comparingDouble((RotatedRect r) -> -r.size.area()));
        return out.size() > MAX_LINES ? out.subList(0, MAX_LINES) : out;
    }

    private static Size scaled(Size s, double angle, double sx, double sy) {
        // OpenCV's angle tells which side lies along x: near 0/180 width is horizontal, near 90 it is vertical
        boolean flat = Math.abs(Math.cos(Math.toRadians(angle))) >= Math.abs(Math.sin(Math.toRadians(angle)));
        return flat ? new Size(s.width * sx, s.height * sy) : new Size(s.width * sy, s.height * sx);
    }

    /** Mean text probability inside the box (its upright bounding box, masked to the box). */
    private static double score(Mat map, RotatedRect r) {
        var rect = r.boundingRect();
        int x0 = Math.max(0, rect.x), y0 = Math.max(0, rect.y);
        int x1 = Math.min(map.cols() - 1, rect.x + rect.width), y1 = Math.min(map.rows() - 1, rect.y + rect.height);
        if (x1 <= x0 || y1 <= y0) return 0;
        Mat roi = map.submat(y0, y1 + 1, x0, x1 + 1);
        Mat mask = Mat.zeros(roi.size(), CvType.CV_8U);
        Point[] pts = new Point[4];
        r.points(pts);
        for (var p : pts) {
            p.x -= x0;
            p.y -= y0;
        }
        Imgproc.fillPoly(mask, List.of(new MatOfPoint(pts)), new Scalar(1));
        double s = Core.mean(roi, mask).val[0];
        mask.release();
        return s;
    }

    /** The line cut out and turned upright. */
    private static Mat straighten(Mat bgr, RotatedRect r) {
        Point[] p = new Point[4];
        r.points(p);
        // order: top-left, top-right, bottom-right, bottom-left
        var byX = Arrays.stream(p).sorted(Comparator.comparingDouble((Point q) -> q.x)).toArray(Point[]::new);
        Point[] left = {byX[0], byX[1]}, right = {byX[2], byX[3]};
        Arrays.sort(left, Comparator.comparingDouble((Point q) -> q.y));
        Arrays.sort(right, Comparator.comparingDouble((Point q) -> q.y));
        Point tl = left[0], bl = left[1], tr = right[0], br = right[1];
        int cw = (int) Math.max(distance(tl, tr), distance(bl, br));
        int ch = (int) Math.max(distance(tl, bl), distance(tr, br));
        cw = Math.max(cw, 1);
        ch = Math.max(ch, 1);
        Mat out = OpenCv.flatten(bgr, cw, ch, Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE, tl, tr, br, bl);
        if ((double) ch / cw >= 1.5) Core.rotate(out, out, Core.ROTATE_90_COUNTERCLOCKWISE);
        return out;
    }

    record Read(String text, float confidence) {}

    /** Reads each line; lines of similar shape go through the reader together. */
    private List<Read> recognise(List<Mat> crops) throws OrtException {
        var out = new ArrayList<Read>(Collections.nCopies(crops.size(), new Read("", 0)));
        Integer[] order = new Integer[crops.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, Comparator.comparingDouble(i -> (double) crops.get(i).cols() / crops.get(i).rows()));
        for (int from = 0; from < order.length; from += 6) {
            int to = Math.min(order.length, from + 6);
            double maxRatio = 0;
            for (int k = from; k < to; k++) maxRatio = Math.max(maxRatio, (double) crops.get(order[k]).cols() / crops.get(order[k]).rows());
            int width = Math.max(8, (int) (REC_H * maxRatio));
            int n = to - from;
            float[] in = new float[n * 3 * REC_H * width];
            for (int k = from; k < to; k++) put(crops.get(order[k]), width, in, (k - from) * 3 * REC_H * width);
            try (var t = OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(in), new long[]{n, 3, REC_H, width});
                 var r = rec.run(Map.of(rec.getInputNames().iterator().next(), t))) {
                float[][][] probs = (float[][][]) r.get(0).getValue();
                for (int k = from; k < to; k++) out.set(order[k], decode(probs[k - from]));
            }
        }
        return out;
    }

    private static void put(Mat crop, int width, float[] in, int base) {
        double ratio = (double) crop.cols() / crop.rows();
        int w = Math.min(width, (int) Math.ceil(REC_H * ratio));
        Mat small = new Mat();
        Imgproc.resize(crop, small, new Size(w, REC_H));
        byte[] px = new byte[w * REC_H * 3];
        small.get(0, 0, px);
        small.release();
        int plane = REC_H * width;
        // channels as OpenCV has them, scaled to -1..1; the rest of the row stays 0 (padding)
        for (int y = 0; y < REC_H; y++)
            for (int x = 0; x < w; x++)
                for (int c = 0; c < 3; c++)
                    in[base + c * plane + y * width + x] = ((px[(y * w + x) * 3 + c] & 0xff) / 255f - 0.5f) / 0.5f;
    }

    /** Greedy CTC: the likeliest class per step, repeats and "no character" dropped. */
    Read decode(float[][] steps) {
        var sb = new StringBuilder();
        double conf = 0;
        int count = 0, last = 0;
        for (float[] p : steps) {
            int best = 0;
            for (int c = 1; c < p.length; c++) if (p[c] > p[best]) best = c;
            if (best != 0 && best != last && best < chars.length) {
                sb.append(chars[best]);
                conf += p[best];
                count++;
            }
            last = best;
        }
        return new Read(sb.toString(), count == 0 ? 0 : (float) (conf / count));
    }

    @Override
    public synchronized void close() throws OrtException {
        if (det != null) det.close();
        if (rec != null) rec.close();
    }
}
