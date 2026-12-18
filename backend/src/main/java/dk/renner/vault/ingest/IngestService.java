package dk.renner.vault.ingest;

import dk.renner.vault.ingest.ImportResult.Status;
import dk.renner.vault.shared.Hashing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Single entry point for getting any file into the database.
 * <ol>
 *   <li>Detect the file type from its content.</li>
 *   <li>Hash it: identical bytes imported before are reported as a duplicate and skipped.</li>
 *   <li>Hand it to the matching {@link FileImporter}, which de-duplicates at row level
 *       (order ids, price guide dates, product ids).</li>
 * </ol>
 */
@Service
public class IngestService {
    private static final Logger log = LoggerFactory.getLogger(IngestService.class);

    private final Map<FileKind, FileImporter> importers = new EnumMap<>(FileKind.class);
    private final SourceFileRepository sourceFiles;
    private final TransactionTemplate tx;

    public IngestService(List<FileImporter> importers, SourceFileRepository sourceFiles, TransactionTemplate tx) {
        importers.forEach(i -> this.importers.put(i.kind(), i));
        this.sourceFiles = sourceFiles;
        this.tx = tx;
    }

    public ImportResult ingest(Path file, String displayName) {
        FileKind kind = FileKind.UNKNOWN;
        try {
            kind = FileSniffer.detect(file);
            FileImporter importer = importers.get(kind);
            if (importer == null) {
                return new ImportResult(displayName, kind, Status.SKIPPED,
                        "Not a Cardmarket order export, price guide or product list", null, 0, 0);
            }

            String sha = Hashing.sha256(file);
            var existing = sourceFiles.findBySha256(sha);
            if (existing.isPresent()) {
                var e = existing.get();
                return new ImportResult(displayName, kind, Status.DUPLICATE,
                        "Identical file already imported on " + e.importedAt().substring(0, 10)
                                + " (as " + e.fileName() + ")", e.id(), 0, 0);
            }

            long size = Files.size(file);
            final FileKind k = kind;
            return tx.execute(status -> {
                long id = sourceFiles.insert(sha, displayName, k, size);
                FileImporter.Counts counts = importer.importFile(file, id);
                sourceFiles.setSummary(id, counts.message());
                return ImportResult.of(displayName, k, id, counts.added(), counts.duplicates(), counts.message());
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (RuntimeException e) {
            log.warn("Import of {} failed", displayName, e);
            return new ImportResult(displayName, kind, Status.FAILED, String.valueOf(e.getMessage()), null, 0, 0);
        }
    }
}
