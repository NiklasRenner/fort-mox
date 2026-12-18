package dk.renner.vault.scans.recognition;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.Map;

/**
 * Turns a picture of a card (roughly cropped to the card) into a 256-number fingerprint: pictures of the same card
 * get fingerprints that point the same way. Same preprocessing for Scryfall's images and for camera frames:
 * RGB, 320 x 448, ImageNet mean/std, channels first.
 */
@Component
public class CardEmbedder implements AutoCloseable {
    public static final int DIM = 256;
    static final int W = 320, H = 448;
    private static final float[] MEAN = {0.485f, 0.456f, 0.406f};
    private static final float[] STD = {0.229f, 0.224f, 0.225f};

    private final ModelFiles files;
    private volatile OrtSession session;
    private OrtEnvironment env;

    public CardEmbedder(ModelFiles files) {
        this.files = files;
    }

    public boolean ready() {
        return session != null || files.present(ModelFiles.Model.EMBEDDING);
    }

    private OrtSession session() throws IOException, InterruptedException, OrtException {
        if (session == null) {
            synchronized (this) {
                if (session == null) {
                    var path = files.ensure(ModelFiles.Model.EMBEDDING);
                    env = OrtEnvironment.getEnvironment();
                    var opts = new OrtSession.SessionOptions();
                    // leave the PC usable while the index builds
                    opts.setIntraOpNumThreads(Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
                    session = env.createSession(path.toString(), opts);
                }
            }
        }
        return session;
    }

    /** One fingerprint per image (BGR, as OpenCV decodes), unit length. */
    public float[][] embed(List<Mat> bgrImages) throws IOException, InterruptedException {
        if (bgrImages.isEmpty()) return new float[0][];
        OpenCv.load();
        try {
            var s = session();
            int n = bgrImages.size();
            FloatBuffer input = FloatBuffer.allocate(n * 3 * H * W);
            for (Mat bgr : bgrImages) put(bgr, input);
            input.rewind();
            try (var tensor = OnnxTensor.createTensor(env, input, new long[]{n, 3, H, W});
                 var result = s.run(Map.of("input", tensor))) {
                float[][] out = (float[][]) result.get(0).getValue();
                for (float[] v : out) normalise(v);
                return out;
            }
        } catch (OrtException e) {
            throw new IOException("Card model failed: " + e.getMessage(), e);
        }
    }

    public float[] embed(Mat bgr) throws IOException, InterruptedException {
        return embed(List.of(bgr))[0];
    }

    private static void put(Mat bgr, FloatBuffer out) {
        Mat small = new Mat();
        Imgproc.resize(bgr, small, new Size(W, H), 0, 0, Imgproc.INTER_AREA);
        byte[] px = new byte[W * H * 3];
        small.get(0, 0, px);
        small.release();
        int base = out.position();
        int plane = W * H;
        for (int i = 0; i < plane; i++) {
            for (int c = 0; c < 3; c++) {
                // OpenCV is BGR: channel c of RGB is byte 2 - c
                float v = (px[i * 3 + (2 - c)] & 0xff) / 255f;
                out.put(base + c * plane + i, (v - MEAN[c]) / STD[c]);
            }
        }
        out.position(base + 3 * plane);
    }

    static void normalise(float[] v) {
        double sum = 0;
        for (float x : v) sum += x * x;
        float n = (float) Math.sqrt(sum);
        if (n > 0) for (int i = 0; i < v.length; i++) v[i] /= n;
    }

    @Override
    public synchronized void close() throws OrtException {
        if (session != null) session.close();
    }
}
