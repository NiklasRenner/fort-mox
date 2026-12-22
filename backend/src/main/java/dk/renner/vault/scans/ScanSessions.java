package dk.renner.vault.scans;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Scan sessions: one sitting at the live scanner, typically one deck. There is at most one open session; every card
 * the scanner keeps joins it (one is started, with a date name, when none is open). Ending it closes it, so the next
 * card starts a new one. Add scanned cards lists the cards per session.
 */
@Service
public class ScanSessions {
    private final JdbcClient jdbc;
    private final Clock clock;

    public ScanSessions(JdbcClient jdbc) {
        this.jdbc = jdbc;
        this.clock = Clock.systemDefaultZone();
    }

    /**
     * @param scanned cards the scanner kept in it
     * @param pending of those, still waiting on Add scanned cards
     */
    public record Session(long id, String name, String startedAt, String endedAt, int scanned, int pending) {
        public boolean open() {
            return endedAt == null;
        }
    }

    private static final String SELECT = """
            SELECT s.id, s.name, s.started_at, s.ended_at,
                   COUNT(p.id) AS scanned, COUNT(CASE WHEN p.import_state = 'pending' THEN 1 END) AS pending
              FROM scan_session s LEFT JOIN scan_photo p ON p.session_id = s.id
            """;

    /** Newest first. */
    public List<Session> list() {
        return jdbc.sql(SELECT + " GROUP BY s.id ORDER BY s.id DESC").query(Session.class).list();
    }

    public Optional<Session> find(long id) {
        return jdbc.sql(SELECT + " WHERE s.id = ? GROUP BY s.id").param(id).query(Session.class).optional();
    }

    public Optional<Session> current() {
        return jdbc.sql(SELECT + " WHERE s.ended_at IS NULL GROUP BY s.id ORDER BY s.id DESC LIMIT 1")
                .query(Session.class).optional();
    }

    /** The open session, started now if there is none. */
    public synchronized long currentOrStart() {
        return current().map(Session::id).orElseGet(() -> insert(null));
    }

    /** Ends the open session (if any) and starts a new one; a blank name gets a date name. */
    public synchronized Session start(String name) {
        endOpen();
        return find(insert(name)).orElseThrow();
    }

    public synchronized Optional<Session> rename(long id, String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A session needs a name");
        jdbc.sql("UPDATE scan_session SET name = ? WHERE id = ?").params(name.strip(), id).update();
        return find(id);
    }

    /** Ends that session; the next card scanned starts a new one. */
    public synchronized Optional<Session> end(long id) {
        jdbc.sql("UPDATE scan_session SET ended_at = ? WHERE id = ? AND ended_at IS NULL").params(now(), id).update();
        return find(id);
    }

    private void endOpen() {
        jdbc.sql("UPDATE scan_session SET ended_at = ? WHERE ended_at IS NULL").param(now()).update();
    }

    private long insert(String name) {
        var t = LocalDateTime.now(clock);
        String n = name == null || name.isBlank()
                ? "Scan session " + t.format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH))
                : name.strip();
        var keys = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO scan_session (name, started_at) VALUES (?, ?)").params(n, now()).update(keys);
        return keys.getKey().longValue();
    }

    private String now() {
        return clock.instant().toString();
    }

    /**
     * Deletes a session ({@code id} null: the scans from before sessions). Its cards still waiting on Add scanned
     * cards leave that list without being added; cards already added stay in the collection. The photos are kept
     * (test data), just no longer in a session.
     * @return how many waiting cards left the list
     */
    @Transactional
    public synchronized int delete(Long id) {
        String which = id == null ? "session_id IS NULL" : "session_id = :id";
        var sql = jdbc.sql("UPDATE scan_photo SET import_state = 'skipped' WHERE import_state = 'pending' AND " + which);
        int dropped = (id == null ? sql : sql.param("id", id)).update();
        if (id != null) {
            jdbc.sql("UPDATE scan_photo SET session_id = NULL WHERE session_id = ?").param(id).update();
            jdbc.sql("DELETE FROM scan_session WHERE id = ?").param(id).update();
        }
        return dropped;
    }

    /** Puts a scan in a session. */
    public void join(long photoId, long sessionId) {
        jdbc.sql("UPDATE scan_photo SET session_id = ? WHERE id = ? AND session_id IS NULL").params(sessionId, photoId).update();
    }
}
