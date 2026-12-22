-- Scan sessions: one sitting at the live scanner, e.g. one deck. Scans join the open session (one is started when
-- none is open); "End session" closes it. Add scanned cards can then be worked through a session (or several) at a time.
--   ended_at  NULL while it's the open session
CREATE TABLE scan_session (
    id         INTEGER PRIMARY KEY,
    name       TEXT NOT NULL,
    started_at TEXT NOT NULL,
    ended_at   TEXT
);
ALTER TABLE scan_photo ADD COLUMN session_id INTEGER REFERENCES scan_session(id);
CREATE INDEX idx_scan_photo_session ON scan_photo(session_id);
