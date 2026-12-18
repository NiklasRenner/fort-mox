package dk.renner.vault.ingest;

/**
 * What happened to one file.
 *
 * @param newRecords      how many new rows the file contributed (orders, prices, products)
 * @param duplicateRecords how many rows were already known and skipped
 */
public record ImportResult(String fileName, FileKind kind, Status status, String message,
                           Long sourceFileId, int newRecords, int duplicateRecords) {

    public enum Status {
        IMPORTED,          // everything was new
        PARTLY_DUPLICATE,  // some content was already known and skipped
        DUPLICATE,         // nothing new: same file or same content imported before
        SKIPPED,           // not a file type we understand
        FAILED
    }

    public static ImportResult of(String fileName, FileKind kind, long sourceFileId, int added, int duplicates, String message) {
        Status status = added == 0 ? Status.DUPLICATE : duplicates > 0 ? Status.PARTLY_DUPLICATE : Status.IMPORTED;
        return new ImportResult(fileName, kind, status, message, sourceFileId, added, duplicates);
    }
}
