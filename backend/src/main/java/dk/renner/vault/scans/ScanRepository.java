package dk.renner.vault.scans;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** SQL for {@code scan_photo}. The label columns are joined with Scryfall's card data for display. */
@Repository
public class ScanRepository {
    private final JdbcClient jdbc;

    public ScanRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** How a photo was taken and, optionally, which card it shows. Every field may be null. */
    public record Tags(Integer idProduct, String printingId, String finish, String sleeve, String lighting, String notes) {}

    /** A photo with its label resolved to a card name, set and collector number (null when unlabelled or unknown). */
    public record Photo(long id, String file, String sha256, String contentType, long bytes, String originalName,
                        String takenAt, Integer idProduct, String printingId, String finish, String sleeve,
                        String lighting, String notes, String name, String setCode, String setName,
                        String collectorNumber, String imageNormal, String source, String guide,
                        String guessPrintingId, Integer guessInliers, Integer guessMs, boolean confirmed,
                        String importState, String finishes, Long sessionId, String versionOptions) {
        /** The printings it could be, the suggested one first, while the version is still to be picked; else empty. */
        List<String> versionIds() {
            return versionOptions == null ? List.of() : List.of(versionOptions.split(","));
        }
    }

    private static final String SELECT = """
            SELECT s.id, s.file, s.sha256, s.content_type, s.bytes, s.original_name, s.taken_at, s.id_product,
                   s.printing_id, s.finish, s.sleeve, s.lighting, s.notes,
                   c.name, c.set_code, c.set_name, c.collector_number, c.image_normal,
                   s.source, s.guide, s.guess_printing_id, s.guess_inliers, s.guess_ms, s.confirmed, s.import_state, c.finishes, s.session_id,
                   s.version_options
              FROM scan_photo s
              LEFT JOIN scryfall_card c ON c.id = s.printing_id
            """;

    public List<Photo> recent(int limit, int offset) {
        return jdbc.sql(SELECT + " ORDER BY s.id DESC LIMIT ? OFFSET ?").params(limit, offset).query(Photo.class).list();
    }

    public List<Photo> all() {
        return jdbc.sql(SELECT + " ORDER BY s.id").query(Photo.class).list();
    }

    /** Photos on the add-to-collection list in that state, oldest first (the order they were scanned). */
    public List<Photo> byImportState(String state) {
        return jdbc.sql(SELECT + " WHERE s.import_state = ? ORDER BY s.id").param(state).query(Photo.class).list();
    }

    public Optional<Photo> find(long id) {
        return jdbc.sql(SELECT + " WHERE s.id = ?").param(id).query(Photo.class).optional();
    }

    public Optional<Photo> findBySha(String sha256) {
        return jdbc.sql(SELECT + " WHERE s.sha256 = ?").param(sha256).query(Photo.class).optional();
    }

    public record Counts(int total, int labelled) {}

    public Counts counts() {
        return jdbc.sql("SELECT COUNT(*) AS total, COUNT(printing_id) AS labelled FROM scan_photo").query(Counts.class).single();
    }

    /** The next file number, so names sort in the order the photos were taken. */
    public long nextId() {
        return jdbc.sql("SELECT COALESCE(MAX(id), 0) + 1 FROM scan_photo").query(Long.class).single();
    }

    public long insert(String file, String sha256, String contentType, long bytes, String originalName, String takenAt, Tags t) {
        var keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO scan_photo (file, sha256, content_type, bytes, original_name, taken_at,
                    id_product, printing_id, finish, sleeve, lighting, notes) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)""")
                .params(file, sha256, contentType, bytes, originalName, takenAt,
                        t.idProduct(), t.printingId(), t.finish(), t.sleeve(), t.lighting(), t.notes())
                .update(keys);
        return keys.getKey().longValue();
    }

    public int update(long id, Tags t) {
        return jdbc.sql("""
                UPDATE scan_photo SET id_product = ?, printing_id = ?, finish = ?, sleeve = ?, lighting = ?, notes = ?
                 WHERE id = ?""")
                .params(t.idProduct(), t.printingId(), t.finish(), t.sleeve(), t.lighting(), t.notes(), id).update();
    }

    /** What the live scanner made of a frame. */
    public void setGuess(long id, String guide, String guessPrintingId, Integer guessInliers, Integer guessMs) {
        jdbc.sql("""
                UPDATE scan_photo SET source = 'live', guide = ?, guess_printing_id = ?, guess_inliers = ?, guess_ms = ?
                 WHERE id = ?""").params(guide, guessPrintingId, guessInliers, guessMs, id).update();
    }

    /** The printings a frame could be, the suggested one first; empty: settled. */
    public void setVersionOptions(long id, List<String> printingIds) {
        jdbc.sql("UPDATE scan_photo SET version_options = ? WHERE id = ?")
                .params(printingIds.isEmpty() ? null : String.join(",", printingIds), id).update();
    }

    public void setConfirmed(long id, boolean confirmed) {
        jdbc.sql("UPDATE scan_photo SET confirmed = ? WHERE id = ?").params(confirmed ? 1 : 0, id).update();
    }

    public int delete(long id) {
        return jdbc.sql("DELETE FROM scan_photo WHERE id = ?").param(id).update();
    }
}
