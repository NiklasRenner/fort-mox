package dk.renner.vault.shared;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

public final class Gzip {
    private Gzip() {}

    /** Compresses {@code source} into {@code target} and deletes the source. Price guides shrink ~8x. */
    public static void compressAndReplace(Path source, Path target) throws IOException {
        try (InputStream in = Files.newInputStream(source);
             OutputStream out = new GZIPOutputStream(Files.newOutputStream(target), 1 << 16)) {
            in.transferTo(out);
        }
        Files.delete(source);
    }
}
