package dk.renner.vault.decks;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Tables deck and deck_card: what is in your decks, nothing derived. */
@Repository
public class DeckRepository {
    private final JdbcClient jdbc;

    public DeckRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Deck(long id, String name, String format, String description, String createdAt, String updatedAt) {}

    /** {@code board} is a {@link DeckText.Board#key()}; {@code finish} nonfoil, foil or etched. */
    public record Card(long id, long deckId, String board, String scryfallId, String finish, int quantity, String addedAt) {}

    public List<Deck> all() {
        return jdbc.sql("SELECT * FROM deck ORDER BY updated_at DESC, id DESC").query(Deck.class).list();
    }

    public Optional<Deck> find(long id) {
        return jdbc.sql("SELECT * FROM deck WHERE id = ?").param(id).query(Deck.class).optional();
    }

    public long create(String name, String format, String description) {
        var keys = new GeneratedKeyHolder();
        String now = Instant.now().toString();
        jdbc.sql("INSERT INTO deck (name, format, description, created_at, updated_at) VALUES (?, ?, ?, ?, ?)")
                .params(name, format, description, now, now).update(keys);
        return keys.getKey().longValue();
    }

    public int update(long id, String name, String format, String description) {
        return jdbc.sql("UPDATE deck SET name = ?, format = ?, description = ?, updated_at = ? WHERE id = ?")
                .params(name, format, description, Instant.now().toString(), id).update();
    }

    /** Marks the deck as changed now (the deck list is ordered by it). */
    public void touch(long id) {
        jdbc.sql("UPDATE deck SET updated_at = ? WHERE id = ?").params(Instant.now().toString(), id).update();
    }

    /** Deletes the deck and its cards (ON DELETE CASCADE). */
    public int delete(long id) {
        return jdbc.sql("DELETE FROM deck WHERE id = ?").param(id).update();
    }

    public List<Card> cards(long deckId) {
        return jdbc.sql("SELECT * FROM deck_card WHERE deck_id = ? ORDER BY id").param(deckId).query(Card.class).list();
    }

    public Optional<Card> card(long deckId, long cardId) {
        return jdbc.sql("SELECT * FROM deck_card WHERE deck_id = ? AND id = ?").params(deckId, cardId)
                .query(Card.class).optional();
    }

    /** Adds copies: a printing + finish already on that board just gets more. Returns the row's id. */
    public long add(long deckId, String board, String scryfallId, String finish, int quantity) {
        jdbc.sql("""
                INSERT INTO deck_card (deck_id, board, scryfall_id, finish, quantity, added_at) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (deck_id, board, scryfall_id, finish) DO UPDATE SET quantity = quantity + excluded.quantity""")
                .params(deckId, board, scryfallId, finish, quantity, Instant.now().toString()).update();
        return jdbc.sql("SELECT id FROM deck_card WHERE deck_id = ? AND board = ? AND scryfall_id = ? AND finish = ?")
                .params(deckId, board, scryfallId, finish).query(Long.class).single();
    }

    public void setQuantity(long cardId, int quantity) {
        jdbc.sql("UPDATE deck_card SET quantity = ? WHERE id = ?").params(quantity, cardId).update();
    }

    public int deleteCard(long deckId, long cardId) {
        return jdbc.sql("DELETE FROM deck_card WHERE deck_id = ? AND id = ?").params(deckId, cardId).update();
    }

    public void clear(long deckId) {
        jdbc.sql("DELETE FROM deck_card WHERE deck_id = ?").param(deckId).update();
    }
}
