package dk.renner.vault.ingest;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Recognises a file by its content, not its name, so you can drop anything in without renaming. */
public final class FileSniffer {
    private FileSniffer() {}

    public static FileKind detect(Path file) {
        try (InputStream in = dk.renner.vault.shared.Inputs.open(file)) {
            return detect(in.readNBytes(4096));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static FileKind detect(byte[] head) {
        String text = new String(head, StandardCharsets.UTF_8).replace("﻿", "").stripLeading();
        if (text.startsWith("OrderID;")) return FileKind.ORDER_CSV;
        if (text.startsWith("{")) {
            if (text.contains("\"priceGuides\"")) return FileKind.PRICE_GUIDE;
            if (text.contains("\"products\"")) return FileKind.PRODUCT_CATALOG;
        }
        return FileKind.UNKNOWN;
    }
}
