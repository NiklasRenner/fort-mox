package dk.renner.vault.ingest;

import java.nio.file.Path;

/**
 * One implementation per {@link FileKind}. Implementations live in their own feature package
 * (orders, prices, catalog) and know nothing about uploads, hashing or jobs.
 * Called inside a transaction; throwing rolls the whole file back.
 */
public interface FileImporter {
    FileKind kind();

    /** Imports the file and returns how many records were new vs already known. */
    Counts importFile(Path file, long sourceFileId);

    record Counts(int added, int duplicates, String message) {}
}
