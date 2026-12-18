package dk.renner.vault.shared;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** Tiny key/value store (table app_state) for timestamps like the last Scryfall sync. */
@Repository
public class AppState {
    private final JdbcClient jdbc;

    public AppState(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> get(String key) {
        return jdbc.sql("SELECT value FROM app_state WHERE key = ?").param(key).query(String.class).optional();
    }

    public void put(String key, String value) {
        jdbc.sql("INSERT INTO app_state (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value")
                .params(key, value).update();
    }
}
