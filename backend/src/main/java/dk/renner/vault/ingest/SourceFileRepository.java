package dk.renner.vault.ingest;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class SourceFileRepository {
    private final JdbcClient jdbc;

    public SourceFileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record SourceFile(long id, String sha256, String fileName, String kind, long sizeBytes,
                             String importedAt, String summary) {}

    public Optional<SourceFile> findBySha256(String sha256) {
        return jdbc.sql("SELECT * FROM source_file WHERE sha256 = ?").param(sha256)
                .query(SourceFile.class).optional();
    }

    public long insert(String sha256, String fileName, FileKind kind, long sizeBytes) {
        var keys = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO source_file (sha256, file_name, kind, size_bytes, imported_at) VALUES (?,?,?,?,?)")
                .params(sha256, fileName, kind.name(), sizeBytes, Instant.now().toString())
                .update(keys);
        return keys.getKey().longValue();
    }

    public void setSummary(long id, String summary) {
        jdbc.sql("UPDATE source_file SET summary = ? WHERE id = ?").params(summary, id).update();
    }

    public List<SourceFile> recent(int limit) {
        return jdbc.sql("SELECT * FROM source_file ORDER BY id DESC LIMIT ?").param(limit)
                .query(SourceFile.class).list();
    }
}
