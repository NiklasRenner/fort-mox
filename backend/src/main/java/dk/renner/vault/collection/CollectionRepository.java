package dk.renner.vault.collection;

import dk.renner.vault.prices.Valuation;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class CollectionRepository {
    private final JdbcClient jdbc;

    public CollectionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Item(long id, int idProduct, int quantity, boolean foil, String condition, String language,
                       Long unitPriceCents, String acquiredOn, Long sourceOrderLine, String note, String addedAt) {}

    /** A copy to add. Without a condition or date (a scanned card has neither) it gets the defaults. */
    public record NewItem(int idProduct, int quantity, boolean foil, String condition, String language,
                          Long unitPriceCents, String acquiredOn, String note) {
        public NewItem {
            condition = conditionOrDefault(condition);
            acquiredOn = dateOrToday(acquiredOn);
        }
    }

    /** Every copy has a condition and a date; these fill in one that wasn't given. */
    public static final String DEFAULT_CONDITION = "EX";

    public static String conditionOrDefault(String condition) {
        return condition == null || condition.isBlank() ? DEFAULT_CONDITION : condition;
    }

    public static String dateOrToday(String acquiredOn) {
        return acquiredOn == null || acquiredOn.isBlank() ? LocalDate.now().toString() : acquiredOn;
    }

    public List<Item> all() {
        return jdbc.sql("SELECT * FROM owned_item ORDER BY id").query(Item.class).list();
    }

    public List<Item> itemsForProduct(int idProduct) {
        return jdbc.sql("SELECT * FROM owned_item WHERE id_product = ? ORDER BY acquired_on, id").param(idProduct)
                .query(Item.class).list();
    }

    /**
     * Copies you own of each printing of one card (by oracle id), keyed by Scryfall printing id, or "product:<id>" for
     * a listing with no Scryfall printing. For the card page's "owned" marks on its printings.
     */
    public Map<String, Integer> ownedByPrinting(String oracleId) {
        if (oracleId == null) return Map.of();
        Map<String, Integer> out = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT COALESCE(p.printing_id, 'product:' || p.id_product) AS printing, SUM(o.quantity) AS copies
                FROM owned_item o JOIN product p ON p.id_product = o.id_product
                WHERE p.oracle_id = ? GROUP BY 1 ORDER BY 1""").param(oracleId)
                .query((rs, n) -> out.put(rs.getString("printing"), rs.getInt("copies"))).list();
        return out;
    }

    public long insert(NewItem i) {
        var keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO collection_item (id_product, quantity, foil, condition, language, unit_price_cents,
                    acquired_on, note, added_at) VALUES (?,?,?,?,?,?,?,?,?)""")
                .params(i.idProduct(), i.quantity(), i.foil(), i.condition(), i.language(), i.unitPriceCents(),
                        i.acquiredOn(), i.note(), Instant.now().toString())
                .update(keys);
        return keys.getKey().longValue();
    }

    /** Without a condition the copy keeps the one it has. */
    public int update(long id, int quantity, String condition, String note) {
        return jdbc.sql("UPDATE collection_item SET quantity = ?, condition = COALESCE(NULLIF(TRIM(?), ''), condition), note = ? WHERE id = ?")
                .params(quantity, condition, note, id).update();
    }

    public int delete(long id) {
        return jdbc.sql("DELETE FROM collection_item WHERE id = ?").param(id).update();
    }

    // ----- order lines waiting for an add-to-collection decision -----

    public record PendingLine(long id, int idProduct, String name, String expansion, int quantity, boolean foil,
                              long unitPriceCents, String purchasedAt) {}

    private static final String PENDING_WHERE = """
             FROM order_line l
             JOIN purchase_order o ON o.order_id = l.order_id
             JOIN product p ON p.id_product = l.id_product AND p.is_mtg = 1 AND p.hidden = 0
             WHERE l.kind = 'SINGLE' AND l.collection_status IS NULL AND o.status IS NULL
               AND (:all OR o.source_file_id IN (:files))
            """;

    public List<PendingLine> pending(Collection<Long> sourceFileIds) {
        return jdbc.sql("SELECT l.id, l.id_product, l.name, l.expansion, l.quantity, l.foil, l.unit_price_cents, o.purchased_at"
                        + PENDING_WHERE + " ORDER BY o.purchased_at DESC, l.line_no")
                .param("all", sourceFileIds.isEmpty()).param("files", sourceFileIds.isEmpty() ? List.of(-1L) : sourceFileIds)
                .query(PendingLine.class).list();
    }

    /**
     * Adds every pending line as a collection item. The UNIQUE source_order_line column makes this idempotent. The
     * condition needs its default here: OR IGNORE would silently drop a line without one.
     */
    public int acceptPending(Collection<Long> sourceFileIds) {
        int added = jdbc.sql("""
                INSERT OR IGNORE INTO collection_item (id_product, quantity, foil, condition, language, unit_price_cents,
                    acquired_on, source_order_line, added_at)
                SELECT l.id_product, l.quantity, l.foil, COALESCE(l.condition, :condition), l.language, l.unit_price_cents,
                       SUBSTR(o.purchased_at, 1, 10), l.id, :now""" + PENDING_WHERE)
                .param("now", Instant.now().toString()).param("condition", DEFAULT_CONDITION)
                .param("all", sourceFileIds.isEmpty()).param("files", sourceFileIds.isEmpty() ? List.of(-1L) : sourceFileIds)
                .update();
        markLines("ADDED", "l.id IN (SELECT source_order_line FROM collection_item)", sourceFileIds);
        return added;
    }

    public int declinePending(Collection<Long> sourceFileIds) {
        return markLines("DECLINED", "1 = 1", sourceFileIds);
    }

    private int markLines(String status, String condition, Collection<Long> sourceFileIds) {
        return jdbc.sql("UPDATE order_line SET collection_status = :status WHERE id IN (SELECT l.id" + PENDING_WHERE
                        + " AND " + condition + ")")
                .param("status", status)
                .param("all", sourceFileIds.isEmpty()).param("files", sourceFileIds.isEmpty() ? List.of(-1L) : sourceFileIds)
                .update();
    }

    /** Total value of the collection on each price guide date (cents), each copy valued like today's (Valuation). */
    public record ValuePoint(String date, long valueCents) {}

    public List<ValuePoint> valueHistory() {
        // CROSS JOIN makes SQLite start from your cards and look up their prices by product (primary key). Left to
        // itself it walked every price row of every day (13M rows, ~35 s on real data) via the date index.
        return jdbc.sql("""
                WITH owned AS (SELECT id_product, foil, SUM(quantity) AS qty FROM owned_item GROUP BY id_product, foil)
                SELECT pp.guide_date AS date,
                       SUM(o.qty * COALESCE(%s, 0)) AS value_cents
                FROM owned o
                CROSS JOIN product_price pp ON pp.id_product = o.id_product
                GROUP BY pp.guide_date ORDER BY pp.guide_date""".formatted(
                        Valuation.copyValueSql("o.foil = 1", "pp.value", "pp.value_foil")))
                .query(ValuePoint.class).list();
    }
}
