package dk.renner.vault.prices;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Biggest risers and fallers over the {@link PriceDates.Window#MOVERS} window, measured on the same value as
 * everything else (product_price.value / value_foil: the higher of trend and low, ignoring a lone low over 10x the trend), so a spike shows up as soon as the
 * cheapest copies are above the lagging trend.
 */
@Service
public class MarketMovers {
    private final JdbcClient jdbc;
    private final PriceDates priceDates;

    public MarketMovers(JdbcClient jdbc, PriceDates priceDates) {
        this.jdbc = jdbc;
        this.priceDates = priceDates;
    }

    public record Move(int idProduct, boolean foil, long fromCents, long toCents) {
        public double changePct() {
            return 100.0 * (toCents - fromCents) / fromCents;
        }
    }

    public record Movers(PriceDates.Dates dates, List<Move> risers, List<Move> fallers) {}

    /**
     * @param minCents leaves out cards worth less than this on either day (bulk noise)
     * @param era      only printings released in this period
     */
    public Movers movers(long minCents, Era era, boolean foil, int limit) {
        var dates = priceDates.compare(PriceDates.Window.MOVERS);
        if (dates.empty()) return new Movers(dates, List.of(), List.of());
        return new Movers(dates, query(dates, minCents, era, foil, true, limit),
                query(dates, minCents, era, foil, false, limit));
    }

    private List<Move> query(PriceDates.Dates dates, long minCents, Era era, boolean foil, boolean rising, int limit) {
        String col = foil ? "value_foil" : "value";
        String sql = """
                SELECT a.id_product, %d AS foil, b.%s AS from_cents, a.%s AS to_cents
                FROM product_price a
                JOIN product_price b ON b.id_product = a.id_product AND b.guide_date = :from
                JOIN product p ON p.id_product = a.id_product
                WHERE a.guide_date = :to AND a.%s >= :min AND b.%s >= :min AND p.is_mtg = 1 AND p.hidden = 0 AND %s
                ORDER BY (a.%s * 1.0 / b.%s) %s, a.id_product
                LIMIT :limit""".formatted(foil ? 1 : 0, col, col, col, col, era.condition("p.released_at"), col, col,
                rising ? "DESC" : "ASC");
        return jdbc.sql(sql).param("from", dates.previous()).param("to", dates.latest()).param("min", minCents)
                .param("limit", limit).query(Move.class).list();
    }
}
