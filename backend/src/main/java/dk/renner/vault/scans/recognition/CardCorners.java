package dk.renner.vault.scans.recognition;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.Map;

/**
 * Finds a card's four corners anywhere in a frame (dhvazquez/mtg_card_pose_estimation). Rough (a few percent of the
 * card off), but it finds a card held in a hand or away from the guide, which is what the shortlist needs. Input:
 * the frame squashed to 640 x 640, RGB 0..1; output: scored candidates with corners as fractions of the frame.
 * Its score also says whether there's a card in the frame at all, which keeps the scanner from shooting the table.
 */
@Component
public class CardCorners implements AutoCloseable {
    static final int SIDE = 640;
    /**
     * The model's score is a logit. On the first real scanning sessions, frames with a card scored 1.9 to 6.9 and
     * empty ones (sofa, table, room) at most 0.9; a small card far away scored below 0.
     */
    public static final float CARD_SCORE = 1.5f;

    /** The best candidate's score and corners (pixels of the frame). */
    public record Found(float score, Point[] quad) {
        public boolean isCard() {
            return score >= CARD_SCORE;
        }
    }

    private final ModelFiles files;
    private volatile OrtSession session;
    private OrtEnvironment env;

    public CardCorners(ModelFiles files) {
        this.files = files;
    }

    private OrtSession session() throws IOException, InterruptedException, OrtException {
        if (session == null) {
            synchronized (this) {
                if (session == null) {
                    var path = files.ensure(ModelFiles.Model.CORNERS);
                    env = OrtEnvironment.getEnvironment();
                    var opts = new OrtSession.SessionOptions();
                    opts.setIntraOpNumThreads(Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
                    session = env.createSession(path.toString(), opts);
                }
            }
        }
        return session;
    }

    /** The most likely card in {@code bgr}, or null when the model returns nothing. */
    public Found find(Mat bgr) throws IOException, InterruptedException {
        OpenCv.load();
        Mat small = new Mat();
        Imgproc.resize(bgr, small, new Size(SIDE, SIDE), 0, 0, Imgproc.INTER_LINEAR);
        byte[] px = new byte[SIDE * SIDE * 3];
        small.get(0, 0, px);
        small.release();
        int plane = SIDE * SIDE;
        FloatBuffer in = FloatBuffer.allocate(3 * plane);
        for (int i = 0; i < plane; i++)
            for (int c = 0; c < 3; c++) in.put(c * plane + i, (px[i * 3 + (2 - c)] & 0xff) / 255f);
        try {
            var s = session();
            try (var t = OnnxTensor.createTensor(env, in, new long[]{1, 3, SIDE, SIDE});
                 var r = s.run(Map.of("image", t))) {
                float[] scores = ((float[][]) r.get(0).getValue())[0];
                float[][][] kps = ((float[][][][]) r.get(2).getValue())[0];
                int best = 0;
                for (int i = 1; i < scores.length; i++) if (scores[i] > scores[best]) best = i;
                if (scores.length == 0) return null;
                var out = new Point[4];
                for (int k = 0; k < 4; k++) out[k] = new Point(kps[best][k][0] * bgr.width(), kps[best][k][1] * bgr.height());
                return new Found(scores[best], out);
            }
        } catch (OrtException e) {
            throw new IOException("Card corner model failed: " + e.getMessage(), e);
        }
    }

    /** The card flattened to the embedding's 320 x 448, corners sorted so the card is upright-ish. */
    public static Mat flatten(Mat bgr, Point[] q) {
        Point tl = q[0], tr = q[0], br = q[0], bl = q[0];
        for (Point p : q) {
            if (p.x + p.y < tl.x + tl.y) tl = p;
            if (p.x + p.y > br.x + br.y) br = p;
            if (p.y - p.x < tr.y - tr.x) tr = p;
            if (p.y - p.x > bl.y - bl.x) bl = p;
        }
        var m = Imgproc.getPerspectiveTransform(new MatOfPoint2f(tl, tr, br, bl),
                new MatOfPoint2f(new Point(0, 0), new Point(CardEmbedder.W, 0), new Point(CardEmbedder.W, CardEmbedder.H),
                        new Point(0, CardEmbedder.H)));
        Mat out = new Mat();
        Imgproc.warpPerspective(bgr, out, m, new Size(CardEmbedder.W, CardEmbedder.H));
        return out;
    }

    @Override
    public synchronized void close() throws OrtException {
        if (session != null) session.close();
    }
}
