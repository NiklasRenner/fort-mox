package dk.renner.vault.scans;

import dk.renner.vault.AppTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

/** Scan sessions: one open at a time, scans join it, ending it makes the next scan start a new one. */
class ScanSessionsTest extends AppTest {    @Autowired ScanSessions sessions;
    @Autowired ScanImport toAdd;
    @Autowired ScanRepository repo;

    long scan() {
        long id = jdbc.sql("SELECT COALESCE(MAX(id), 0) + 1 FROM scan_photo").query(Long.class).single();
        jdbc.sql("""
                INSERT INTO scan_photo (id, file, sha256, content_type, bytes, taken_at, source)
                VALUES (?,?,?,?,?,?,'live')""")
                .params(id, "s" + id + ".jpg", "ssha" + id, "image/jpeg", 1, "2026-12-18T00:00:00Z").update();
        toAdd.enlist(id);
        sessions.join(id, sessions.currentOrStart()); // what the live scanner does
        return id;
    }

    @Test
    void scansJoinTheOpenSessionUntilItEnds() {
        jdbc.sql("UPDATE scan_session SET ended_at = '2026-01-01' WHERE ended_at IS NULL").update();
        long a = scan(), b = scan();
        var first = sessions.current().orElseThrow();
        assertThat(first.name()).startsWith("Scan session ");
        assertThat(first.scanned()).isEqualTo(2);
        assertThat(first.pending()).isEqualTo(2);
        assertThat(repo.find(a).orElseThrow().sessionId()).isEqualTo(first.id());
        assertThat(repo.find(b).orElseThrow().sessionId()).isEqualTo(first.id());

        sessions.rename(first.id(), "Gix deck");
        sessions.end(first.id());
        assertThat(sessions.current()).isEmpty();
        long c = scan(); // starts a new one
        var second = sessions.current().orElseThrow();
        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(repo.find(c).orElseThrow().sessionId()).isEqualTo(second.id());

        toAdd.skip(a);
        var gix = sessions.find(first.id()).orElseThrow();
        assertThat(gix.name()).isEqualTo("Gix deck");
        assertThat(gix.open()).isFalse();
        assertThat(gix.pending()).isEqualTo(1);
        assertThat(gix.scanned()).isEqualTo(2);

        // deleting a session takes its waiting cards off the list; the photos stay
        assertThat(sessions.delete(first.id())).isEqualTo(1); // b (a was skipped already)
        assertThat(sessions.find(first.id())).isEmpty();
        assertThat(repo.find(b).orElseThrow().importState()).isEqualTo(ScanImport.SKIPPED);
        assertThat(repo.find(b).orElseThrow().sessionId()).isNull();
        assertThat(repo.find(c).orElseThrow().importState()).isEqualTo(ScanImport.PENDING);

        // starting one by name ends the open one
        var third = sessions.start("Shuri deck");
        assertThat(third.name()).isEqualTo("Shuri deck");
        assertThat(sessions.find(second.id()).orElseThrow().open()).isFalse();
        assertThat(sessions.current().orElseThrow().id()).isEqualTo(third.id());
    }
}
