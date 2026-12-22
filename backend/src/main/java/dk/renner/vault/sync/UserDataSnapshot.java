package dk.renner.vault.sync;

import dk.renner.vault.collection.CollectionRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Turns your own data (orders, collection and the order files they came from) into a few readable text files,
 * and back. One JSON object per line, in a stable order, so git diffs show exactly what changed.
 * Prices, the card catalog and Scryfall data are left out: they are downloaded again anyway.
 */
@Component
public class UserDataSnapshot {
    public static final String IMPORTS = "imports.jsonl";
    public static final String ORDERS = "orders.jsonl";
    public static final String COLLECTION = "collection.jsonl";
    public static final String README = "README.md";
    public static final String LINKS = "card-links.jsonl";
    public static final String DECKS = "decks.jsonl";
    public static final String DECK_CARDS = "deck-cards.jsonl";

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final JsonMapper json = JsonMapper.builder().build();

    public UserDataSnapshot(JdbcClient jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /** The files to commit, by path. */
    public Map<String, String> export() {
        var imports = jdbc.sql("""
                SELECT sha256, file_name AS fileName, kind, size_bytes AS sizeBytes, imported_at AS importedAt, summary
                FROM source_file WHERE kind = 'ORDER_CSV' ORDER BY imported_at, sha256""").query().listOfRows();

        var lines = jdbc.sql("""
                SELECT order_id AS orderId, line_no AS lineNo, id_product AS idProduct, quantity, name, expansion,
                       collector_number AS collectorNumber, rarity, condition, language, foil, signed, altered,
                       unit_price_cents AS unitPriceCents, kind, raw_description AS rawDescription,
                       collection_status AS collectionStatus
                FROM order_line ORDER BY order_id, line_no""").query().listOfRows();
        Map<Object, List<Map<String, Object>>> linesByOrder = new HashMap<>();
        for (var l : lines) linesByOrder.computeIfAbsent(l.remove("orderId"), k -> new ArrayList<>()).add(l);

        var orders = jdbc.sql("""
                SELECT o.order_id AS orderId, f.sha256 AS sourceFile, o.seller_username AS sellerUsername,
                       o.seller_country AS sellerCountry, o.purchased_at AS purchasedAt, o.article_count AS articleCount,
                       o.merchandise_cents AS merchandiseCents, o.shipping_cents AS shippingCents, o.fee_cents AS feeCents,
                       o.total_cents AS totalCents, o.currency, o.status, o.status_note AS statusNote,
                       o.status_at AS statusAt
                FROM purchase_order o JOIN source_file f ON f.id = o.source_file_id
                ORDER BY o.purchased_at, o.order_id""").query().listOfRows();
        for (var o : orders) o.put("lines", linesByOrder.getOrDefault(o.get("orderId"), List.of()));

        var collection = jdbc.sql("""
                SELECT ci.id_product AS idProduct, ci.quantity, ci.foil, ci.condition, ci.language, ci.unit_price_cents AS unitPriceCents,
                       ci.acquired_on AS acquiredOn, ol.order_id AS fromOrder, ol.line_no AS fromOrderLine,
                       ci.note, ci.added_at AS addedAt
                FROM collection_item ci
                LEFT JOIN order_line ol ON ol.id = ci.source_order_line
                ORDER BY ci.id""").query().listOfRows();

        var links = jdbc.sql("""
                SELECT id_product AS idProduct, scryfall_id AS scryfallId, note, created_at AS createdAt
                FROM link_override ORDER BY id_product""").query().listOfRows();

        // One line per deck and one per card, sorted by what they are (never by row id or time added), with no
        // "last changed" times: a backup only changes where a deck did, by the lines that changed.
        var decks = jdbc.sql("SELECT id AS deck, name, format, description, created_at AS createdAt FROM deck ORDER BY id")
                .query().listOfRows();
        var deckCards = jdbc.sql("""
                SELECT deck_id AS deck, board, scryfall_id AS scryfallId, finish, quantity FROM deck_card
                ORDER BY deck_id, CASE board WHEN 'commander' THEN 0 WHEN 'main' THEN 1 ELSE 2 END, scryfall_id, finish""")
                .query().listOfRows();

        int cards = collection.stream().mapToInt(c -> ((Number) c.get("quantity")).intValue()).sum();
        var files = new LinkedHashMap<String, String>();
        files.put(README, readme(cards, collection.size(), orders.size(), imports.size()));
        files.put(IMPORTS, jsonl(imports));
        files.put(ORDERS, jsonl(orders));
        files.put(COLLECTION, jsonl(collection));
        if (!links.isEmpty()) files.put(LINKS, jsonl(links)); // only once you've corrected a card
        if (!decks.isEmpty()) files.put(DECKS, jsonl(decks)); // only once you've made a deck
        if (!deckCards.isEmpty()) files.put(DECK_CARDS, jsonl(deckCards));
        return files;
    }

    /** Short summary for commit messages, e.g. "2191 cards, 490 orders". */
    public static String describe(Map<String, String> files) {
        long rows = lines(files.get(COLLECTION)).size();
        long orders = lines(files.get(ORDERS)).size();
        return rows + " collection rows, " + orders + " orders";
    }

    /**
     * Replaces your orders, collection, decks and order-file records with the ones in {@code files}.
     * Runs in one transaction: it either fully applies or leaves everything as it was.
     */
    public void restore(Map<String, String> files) {
        var imports = parse(files.get(IMPORTS));
        var orders = parse(files.get(ORDERS));
        var collection = parse(files.get(COLLECTION));
        var links = parse(files.get(LINKS));
        var decks = parse(files.get(DECKS));
        var deckCards = parse(files.get(DECK_CARDS));
        tx.executeWithoutResult(s -> {
            jdbc.sql("DELETE FROM deck").update(); // and its cards: ON DELETE CASCADE
            for (var d : decks) {
                var keys = new GeneratedKeyHolder();
                // the deck keeps its id (deck-cards.jsonl refers to it); backups from 18 Dec had none
                jdbc.sql("INSERT INTO deck (id, name, format, description, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)")
                        .params(d.get("deck"), d.get("name"), d.get("format"), d.get("description"), d.get("createdAt"),
                                d.get("createdAt"))
                        .update(keys);
                long deckId = keys.getKey().longValue();
                // those first backups had each deck's cards inside its line
                @SuppressWarnings("unchecked")
                var cards = (List<Map<String, Object>>) d.getOrDefault("cards", List.of());
                for (var c : cards) insertDeckCard(deckId, c, d.get("createdAt"));
            }
            for (var c : deckCards) {
                Object createdAt = jdbc.sql("SELECT created_at FROM deck WHERE id = ?").param(c.get("deck"))
                        .query(String.class).optional().orElse(null);
                insertDeckCard(((Number) c.get("deck")).longValue(), c, createdAt);
            }
            jdbc.sql("DELETE FROM link_override").update();
            for (var l : links) {
                jdbc.sql("INSERT INTO link_override (id_product, scryfall_id, note, created_at) VALUES (?, ?, ?, ?)")
                        .params(l.get("idProduct"), l.get("scryfallId"), l.get("note"), l.get("createdAt")).update();
            }
            jdbc.sql("DELETE FROM collection_item").update();
            jdbc.sql("DELETE FROM order_line").update();
            jdbc.sql("DELETE FROM purchase_order").update();

            // Order-file records decide what counts as "already imported", so they follow the snapshot too.
            Set<String> keep = new HashSet<>();
            for (var f : imports) {
                keep.add(str(f, "sha256"));
                jdbc.sql("""
                        INSERT INTO source_file (sha256, file_name, kind, size_bytes, imported_at, summary)
                        VALUES (:sha, :name, 'ORDER_CSV', :size, :at, :summary)
                        ON CONFLICT(sha256) DO UPDATE SET file_name = excluded.file_name, size_bytes = excluded.size_bytes,
                            imported_at = excluded.imported_at, summary = excluded.summary""")
                        .param("sha", f.get("sha256")).param("name", f.get("fileName")).param("size", f.get("sizeBytes"))
                        .param("at", f.get("importedAt")).param("summary", f.get("summary")).update();
            }
            var stale = jdbc.sql("SELECT sha256 FROM source_file WHERE kind = 'ORDER_CSV'").query(String.class).list();
            for (String sha : stale) {
                if (!keep.contains(sha)) jdbc.sql("DELETE FROM source_file WHERE sha256 = ?").param(sha).update();
            }

            for (var o : orders) {
                Long fileId = sourceFileId(str(o, "sourceFile"), str(o, "orderId"));
                jdbc.sql("""
                        INSERT INTO purchase_order (order_id, source_file_id, seller_username, seller_country, purchased_at,
                            article_count, merchandise_cents, shipping_cents, fee_cents, total_cents, currency,
                            status, status_note, status_at)
                        VALUES (:id, :file, :seller, :country, :at, :articles, :merch, :ship, :fee, :total, :currency,
                            :status, :statusNote, :statusAt)""")
                        .param("id", o.get("orderId")).param("file", fileId)
                        .param("seller", o.get("sellerUsername")).param("country", o.get("sellerCountry"))
                        .param("at", o.get("purchasedAt")).param("articles", o.get("articleCount"))
                        .param("merch", o.get("merchandiseCents")).param("ship", o.get("shippingCents"))
                        .param("fee", o.get("feeCents")).param("total", o.get("totalCents"))
                        .param("currency", o.get("currency")).param("status", o.get("status"))
                        .param("statusNote", o.get("statusNote")).param("statusAt", o.get("statusAt")).update();
                @SuppressWarnings("unchecked")
                var orderLines = (List<Map<String, Object>>) o.getOrDefault("lines", List.of());
                for (var l : orderLines) {
                    jdbc.sql("""
                            INSERT INTO order_line (order_id, line_no, id_product, quantity, name, expansion, collector_number,
                                rarity, condition, language, foil, signed, altered, unit_price_cents, kind, raw_description,
                                collection_status)
                            VALUES (:order, :no, :product, :qty, :name, :exp, :cn, :rarity, :cond, :lang, :foil, :signed,
                                :altered, :price, :kind, :raw, :status)""")
                            .param("order", o.get("orderId")).param("no", l.get("lineNo")).param("product", l.get("idProduct"))
                            .param("qty", l.get("quantity")).param("name", l.get("name")).param("exp", l.get("expansion"))
                            .param("cn", l.get("collectorNumber")).param("rarity", l.get("rarity"))
                            .param("cond", l.get("condition")).param("lang", l.get("language"))
                            .param("foil", l.get("foil")).param("signed", l.get("signed")).param("altered", l.get("altered"))
                            .param("price", l.get("unitPriceCents")).param("kind", l.get("kind"))
                            .param("raw", l.get("rawDescription")).param("status", l.get("collectionStatus")).update();
                }
            }

            for (var c : collection) { // backups from before 22 Dec 2026 have copies without a condition or date
                Long line = c.get("fromOrder") == null ? null : jdbc.sql(
                                "SELECT id FROM order_line WHERE order_id = ? AND line_no = ?")
                        .params(c.get("fromOrder"), c.get("fromOrderLine")).query(Long.class).optional().orElse(null);
                jdbc.sql("""
                        INSERT INTO collection_item (id_product, quantity, foil, condition, language, unit_price_cents,
                            acquired_on, source_order_line, note, added_at)
                        VALUES (:product, :qty, :foil, :cond, :lang, :price, :acquired, :line, :note, :added)""")
                        .param("product", c.get("idProduct")).param("qty", c.get("quantity")).param("foil", c.get("foil"))
                        .param("cond", CollectionRepository.conditionOrDefault(str(c, "condition"))).param("lang", c.get("language"))
                        .param("price", c.get("unitPriceCents"))
                        .param("acquired", CollectionRepository.dateOrToday(acquiredOn(c)))
                        .param("line", line).param("note", c.get("note")).param("added", c.get("addedAt")).update();
            }
        });
    }

    /** The copy's date; an older backup's scanned card has none, so the day it was added (null if that is unknown too). */
    private static String acquiredOn(Map<String, Object> copy) {
        String date = str(copy, "acquiredOn"), added = str(copy, "addedAt");
        if ((date != null && !date.isBlank()) || added == null) return date;
        try {
            return Instant.parse(added).atZone(ZoneId.systemDefault()).toLocalDate().toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private void insertDeckCard(long deckId, Map<String, Object> c, Object addedAt) {
        jdbc.sql("""
                INSERT INTO deck_card (deck_id, board, scryfall_id, finish, quantity, added_at) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (deck_id, board, scryfall_id, finish) DO UPDATE SET quantity = quantity + excluded.quantity""")
                .params(deckId, c.get("board"), c.get("scryfallId"), c.get("finish"), c.get("quantity"),
                        addedAt == null ? Instant.now().toString() : addedAt).update();
    }

    private Long sourceFileId(String sha, String orderId) {
        if (sha == null) throw new IllegalArgumentException("Order " + orderId + " has no source file in the backup");
        return jdbc.sql("SELECT id FROM source_file WHERE sha256 = ?").param(sha).query(Long.class).optional()
                .orElseGet(() -> {
                    // A backup edited by hand might name a file that isn't listed; keep the order anyway.
                    jdbc.sql("""
                            INSERT INTO source_file (sha256, file_name, kind, size_bytes, imported_at, summary)
                            VALUES (?, 'unknown order file', 'ORDER_CSV', 0, datetime('now'), 'Restored from backup')""")
                            .param(sha).update();
                    return jdbc.sql("SELECT id FROM source_file WHERE sha256 = ?").param(sha).query(Long.class).single();
                });
    }

    private String jsonl(List<Map<String, Object>> rows) {
        var sb = new StringBuilder();
        for (var r : rows) sb.append(json.writeValueAsString(r)).append('\n');
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> parse(String text) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String line : lines(text)) out.add(json.readValue(line, LinkedHashMap.class));
        return out;
    }

    private static List<String> lines(String text) {
        if (text == null) return List.of();
        return text.lines().filter(l -> !l.isBlank()).toList();
    }

    private static String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? null : v.toString();
    }

    private static String readme(int cards, int rows, int orders, int files) {
        return """
                # Vault backup

                Your Magic collection, written by the Vault app on your PC. Every sync is a commit, so the history
                is a list of earlier states you can go back to (Vault's Settings page has a "Restore" button for each).

                | File | What's in it |
                |---|---|
                | `collection.jsonl` | Every collection entry: Cardmarket product id, quantity, foil, price paid, when, and the order it came from |
                | `orders.jsonl` | Your Cardmarket orders and their lines (no names or addresses, those are never stored); `status` marks refunded / never received orders, whose cards don't count as owned |
                | `imports.jsonl` | Which order files were imported, by checksum, so re-importing them is still detected |
                | `card-links.jsonl` | Cards you tied to a specific Scryfall printing yourself (only once you have) |
                | `decks.jsonl` | Your decks, one per line: id, name, format |
                | `deck-cards.jsonl` | The cards in them, one per line: deck id, board (commander / main / maybe), Scryfall printing id, finish, quantity |

                One JSON object per line. Prices and card data aren't here: Vault downloads those itself.

                Right now: %d cards in %d collection entries, %d orders from %d order files.
                """.formatted(cards, rows, orders, files);
    }
}
