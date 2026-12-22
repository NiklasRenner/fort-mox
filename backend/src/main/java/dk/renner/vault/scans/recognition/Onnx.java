package dk.renner.vault.scans.recognition;

import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.nio.file.Path;

/** Opens the recognition models, all with the same settings. */
final class Onnx {
    private Onnx() {}

    /** Half the cores: leaves the PC usable while the index builds. */
    static OrtSession open(Path model) throws OrtException {
        var options = new OrtSession.SessionOptions();
        options.setIntraOpNumThreads(Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
        return OrtEnvironment.getEnvironment().createSession(model.toString(), options);
    }
}
