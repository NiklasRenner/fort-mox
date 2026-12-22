package dk.renner.vault.orders;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class OrderRepository {
    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(String orderId) {
        return jdbc.sql("SELECT COUNT(*) FROM purchase_order WHERE order_id = ?").param(orderId)
                .query(Integer.class).single() > 0;
    }

    public void insert(ParsedOrder o, long sourceFileId) {
        jdbc.sql("""
                INSERT INTO purchase_order (order_id, source_file_id, seller_username, seller_country, purchased_at,
                    article_count, merchandise_cents, shipping_cents, fee_cents, total_cents, currency)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)""")
                .params(o.orderId(), sourceFileId, o.sellerUsername(), o.sellerCountry(), o.purchasedAt().toString(),
                        o.articleCount(), o.merchandiseCents(), o.shippingCents(), o.feeCents(), o.totalCents(), o.currency())
                .update();
        for (ParsedLine l : o.lines()) {
            jdbc.sql("""
                    INSERT INTO order_line (order_id, line_no, id_product, quantity, name, expansion, collector_number,
                        rarity, condition, language, foil, signed, altered, unit_price_cents, kind, raw_description)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""")
                    .params(o.orderId(), l.lineNo(), l.idProduct(), l.quantity(), l.name(), l.expansion(),
                            l.collectorNumber(), l.rarity(), l.condition(), l.language(), l.foil(), l.signed(),
                            l.altered(), l.unitPriceCents(), l.kind().name(), l.rawDescription())
                    .update();
        }
    }

    public record OrderSummary(String orderId, String purchasedAt, String sellerUsername, String sellerCountry,
                               int articleCount, long merchandiseCents, long shippingCents, long feeCents,
                               long totalCents, String sourceFile, String status, String statusNote, String statusAt,
                               int collectionCards) {}

    /** Why an order's cards aren't in your collection. */
    public enum Status { REFUNDED, NOT_RECEIVED }

    private static final String ORDER_SELECT = """
            SELECT o.order_id, o.purchased_at, o.seller_username, o.seller_country, o.article_count,
                   o.merchandise_cents, o.shipping_cents, o.fee_cents, o.total_cents, f.file_name AS source_file,
                   o.status, o.status_note, o.status_at,
                   (SELECT COALESCE(SUM(ci.quantity), 0) FROM collection_item ci JOIN order_line l ON l.id = ci.source_order_line
                    WHERE l.order_id = o.order_id) AS collection_cards
            FROM purchase_order o JOIN source_file f ON f.id = o.source_file_id
            """;

    public Optional<OrderSummary> find(String orderId) {
        return jdbc.sql(ORDER_SELECT + " WHERE o.order_id = ?").param(orderId).query(OrderSummary.class).optional();
    }

    /** Marks (or with null, unmarks) an order. Returns false if there is no such order. */
    public boolean setStatus(String orderId, Status status, String note) {
        return jdbc.sql("UPDATE purchase_order SET status = ?, status_note = ?, status_at = ? WHERE order_id = ?")
                .params(status == null ? null : status.name(), status == null ? null : note,
                        status == null ? null : Instant.now().toString(), orderId)
                .update() > 0;
    }

    public List<OrderSummary> list() {
        return jdbc.sql(ORDER_SELECT + " ORDER BY o.purchased_at DESC").query(OrderSummary.class).list();
    }

    public record LineView(long id, String orderId, int lineNo, int idProduct, int quantity, String name,
                           String expansion, String collectorNumber, String rarity, String condition,
                           String language, boolean foil, long unitPriceCents, String kind, String collectionStatus,
                           String purchasedAt, String orderStatus, int inCollection) {}

    private static final String LINE_SELECT = """
            SELECT l.id, l.order_id, l.line_no, l.id_product, l.quantity, l.name, l.expansion, l.collector_number,
                   l.rarity, l.condition, l.language, l.foil, l.unit_price_cents, l.kind, l.collection_status,
                   o.purchased_at, o.status AS order_status,
                   (SELECT COALESCE(SUM(ci.quantity), 0) FROM collection_item ci WHERE ci.source_order_line = l.id) AS in_collection
            FROM order_line l JOIN purchase_order o ON o.order_id = l.order_id
            """;

    public List<LineView> lines(String orderId) {
        return jdbc.sql(LINE_SELECT + " WHERE l.order_id = ? ORDER BY l.line_no").param(orderId)
                .query(LineView.class).list();
    }

    public List<LineView> linesForProduct(int idProduct) {
        return jdbc.sql(LINE_SELECT + " WHERE l.id_product = ? ORDER BY o.purchased_at").param(idProduct)
                .query(LineView.class).list();
    }
}
