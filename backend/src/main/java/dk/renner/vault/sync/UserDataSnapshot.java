package dk.renner.vault.sync;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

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
                SELECT ci.id_product AS idProduct, COALESCE(p.name, ol.name) AS name, p.set_name AS setName,
                       ci.quantity, ci.foil, ci.condition, ci.language, ci.unit_price_cents AS unitPriceCents,
                       ci.acquired_on AS acquiredOn, ol.order_id AS fromOrder, ol.line_no AS fromOrderLine,
                       ci.note, ci.added_at AS addedAt
                FROM collection_item ci
                LEFT JOIN product p ON p.id_product = ci.id_product
                LEFT JOIN order_line ol ON ol.id = ci.source_order_line
                ORDER BY ci.id""").query().listOfRows();

        var links = jdbc.sql("""
                SELECT o.id_product AS idProduct, cp.name AS cardmarketName, o.scryfall_id AS scryfallId,
                       sc.name AS scryfallName, sc.set_name AS scryfallSet, sc.collector_number AS collectorNumber,
                       o.note, o.created_at AS createdAt
                FROM link_override o LEFT JOIN cm_product cp ON cp.id_product = o.id_product
                LEFT JOIN scryfall_card sc ON sc.id = o.scryfall_id
                ORDER BY o.id_product""").query().listOfRows();

        int cards = collection.stream().mapToInt(c -> ((Number) c.get("quantity")).intValue()).sum();
        var files = new LinkedHashMap<String, String>();
        files.put(README, readme(cards, collection.size(), orders.size(), imports.size()));
        files.put(IMPORTS, jsonl(imports));
        files.put(ORDERS, jsonl(orders));
        files.put(COLLECTION, jsonl(collection));
        if (!links.isEmpty()) files.put(LINKS, jsonl(links)); // only once you've corrected a card
        return files;
    }

    /** Short summary for commit messages, e.g. "2191 cards, 490 orders". */
    public static String describe(Map<String, String> files) {
        long rows = lines(files.get(COLLECTION)).size();
        long orders = lines(files.get(ORDERS)).size();
        return rows + " collection rows, " + orders + " orders";
    }

    /**
     * Replaces your orders, collection and order-file records with the ones in {@code files}.
     * Runs in one transaction: it either fully applies or leaves everything as it was.
     */
    public void restore(Map<String, String> files) {
        var imports = parse(files.get(IMPORTS));
        var orders = parse(files.get(ORDERS));
        var collection = parse(files.get(COLLECTION));
        var links = parse(files.get(LINKS));
        tx.executeWithoutResult(s -> {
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

            for (var c : collection) {
                Long line = c.get("fromOrder") == null ? null : jdbc.sql(
                                "SELECT id FROM order_line WHERE order_id = ? AND line_no = ?")
                        .params(c.get("fromOrder"), c.get("fromOrderLine")).query(Long.class).optional().orElse(null);
                jdbc.sql("""
                        INSERT INTO collection_item (id_product, quantity, foil, condition, language, unit_price_cents,
                            acquired_on, source_order_line, note, added_at)
                        VALUES (:product, :qty, :foil, :cond, :lang, :price, :acquired, :line, :note, :added)""")
                        .param("product", c.get("idProduct")).param("qty", c.get("quantity")).param("foil", c.get("foil"))
                        .param("cond", c.get("condition")).param("lang", c.get("language"))
                        .param("price", c.get("unitPriceCents")).param("acquired", c.get("acquiredOn"))
                        .param("line", line).param("note", c.get("note")).param("added", c.get("addedAt")).update();
            }
        });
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
                | `collection.jsonl` | Every collection entry: card, quantity, foil, price paid, when, and the order it came from |
                | `orders.jsonl` | Your Cardmarket orders and their lines (no names or addresses, those are never stored); `status` marks refunded / never received orders, whose cards don't count as owned |
                | `imports.jsonl` | Which order files were imported, by checksum, so re-importing them is still detected |
                | `card-links.jsonl` | Cards you tied to a specific Scryfall printing yourself (only once you have) |

                One JSON object per line. Prices and card data aren't here: Vault downloads those itself.

                Right now: %d cards in %d collection entries, %d orders from %d order files.
                """.formatted(cards, rows, orders, files);
    }
}
