package dk.renner.vault.scans.recognition;

import dk.renner.vault.config.VaultProperties;
import dk.renner.vault.shared.Hashing;
import dk.renner.vault.shared.Http;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The models, downloaded once into {@code <data-dir>/models}: the two card models by Diego Vazquez on Hugging Face
 * (MIT licence), the card embedding (dhvazquez/mtg_card_identification_embeddings) and the card corner finder
 * (dhvazquez/mtg_card_pose_estimation), each fp32 export with its weights in a second file next to the graph; and
 * PaddleOCR's English text finder and reader (PP-OCRv3, Apache 2.0) as ONNX from SWHL/RapidOCR, to read card names.
 * Every file is checked against a known SHA-256, so a changed upload can't silently change what the index means.
 */
@Component
public class ModelFiles {
    private static final Logger log = LoggerFactory.getLogger(ModelFiles.class);

    /** Bump when the embedding model or its preprocessing changes: the index is then rebuilt from scratch. */
    public static final String MODEL_VERSION = "mtg_embed_fp32-20260521";

    /** {@code remote}: where the file is under the model's base URL (its name, unless it sits in a folder there). */
    record ModelFile(String name, String sha256, String remote) {
        ModelFile(String name, String sha256) {
            this(name, sha256, name);
        }
    }

    public enum Model {
        EMBEDDING("card-embedding",
                "https://huggingface.co/dhvazquez/mtg_card_identification_embeddings/resolve/main/20260521-044732/onnx/",
                List.of(new ModelFile("mtg_embed_fp32.onnx", "fa092cdc8a25b0f3b80ee0ec0580fc9b4e0dc03bb49f9b7ffa43b83b88672ed2"),
                        new ModelFile("mtg_embed_fp32.onnx.data", "359a8f5933645fd00b992d0cc2d22cfad51e67705e95084d066b36231c0ae219"))),
        CORNERS("card-corners",
                "https://huggingface.co/dhvazquez/mtg_card_pose_estimation/resolve/main/exports/",
                List.of(new ModelFile("mtg_4kp_s_r4b.onnx", "3d33788e992e4882e37b1d2307994942552413092fdebaf998728cdbda4b5a99"),
                        new ModelFile("mtg_4kp_s_r4b.onnx.data", "8977c772c498a74eeed131322efe13d9ce9bfde4a3bfa5242ba583615f2a3a22"))),
        TEXT("text-reader",
                "https://huggingface.co/SWHL/RapidOCR/resolve/main/",
                List.of(new ModelFile("en_PP-OCRv3_det_infer.onnx", "f139598bc2af4e4b6fe98dec11574e30edfdd91fc94ac1425c18ace3bd5a866b",
                                "PP-OCRv4/en_PP-OCRv3_det_infer.onnx"),
                        new ModelFile("en_PP-OCRv3_rec_infer.onnx", "ef7abd8bd3629ae57ea2c28b425c1bd258a871b93fd2fe7c433946ade9b5d9ea",
                                "PP-OCRv3/en_PP-OCRv3_rec_infer.onnx")));

        final String folder;
        final String base;
        final List<ModelFile> files;

        Model(String folder, String base, List<ModelFile> files) {
            this.folder = folder;
            this.base = base;
            this.files = files;
        }
    }

    private final Path dir;

    public ModelFiles(VaultProperties props) {
        this.dir = props.dataDir().resolve("models");
    }

    /** The model graph, downloading its files first if they're missing (about 30 MB per model). */
    public synchronized Path ensure(Model m) throws IOException, InterruptedException {
        Path folder = dir.resolve(m.folder);
        for (var f : m.files) {
            Path target = folder.resolve(f.name());
            if (Files.exists(target)) continue;
            log.info("Downloading card recognition model file {}", f.name());
            Path tmp = folder.resolve(f.name() + ".download");
            Http.download(m.base + f.remote(), tmp);
            String sha = Hashing.sha256(tmp);
            if (!sha.equals(f.sha256())) {
                Files.deleteIfExists(tmp);
                throw new IOException("Model file " + f.name() + " has an unexpected checksum " + sha);
            }
            Files.move(tmp, target);
        }
        return folder.resolve(m.files.getFirst().name());
    }

    /** One of a model's files, downloading the model first if needed. */
    public Path ensure(Model m, int file) throws IOException, InterruptedException {
        ensure(m);
        return dir.resolve(m.folder).resolve(m.files.get(file).name());
    }
}
