package dk.renner.vault.prices;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class PriceRepository {
    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    public PriceRepository(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    public boolean snapshotExists(LocalDate date) {
        return jdbc.sql("SELECT COUNT(*) FROM price_snapshot WHERE guide_date = ?").param(date.toString())
                .query(Integer.class).single() > 0;
    }

    public void insertSnapshot(LocalDate date, String createdAt, long sourceFileId, int productCount) {
        jdbc.sql("INSERT INTO price_snapshot (guide_date, created_at, source_file_id, product_count) VALUES (?,?,?,?)")
                .params(date.toString(), createdAt, sourceFileId, productCount).update();
    }

    public void insertPoints(LocalDate date, List<PriceGuideReader.Row> rows) {
        String d = date.toString();
        List<Object[]> args = new ArrayList<>(rows.size());
        for (var r : rows) {
            args.add(new Object[]{r.idProduct(), d, r.low(), r.trend(), r.avg(), r.avg1(), r.avg7(), r.avg30(),
                    r.lowFoil(), r.trendFoil(), r.avgFoil(), r.avg1Foil(), r.avg7Foil(), r.avg30Foil()});
        }
        template.batchUpdate("""
                INSERT OR IGNORE INTO price_point (id_product, guide_date, low, trend, avg, avg1, avg7, avg30,
                    low_foil, trend_foil, avg_foil, avg1_foil, avg7_foil, avg30_foil)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)""", args);
        List<Object[]> evidence = new ArrayList<>(rows.size());
        for (var r : rows) evidence.add(new Object[]{r.idProduct(), r.trend() != null, r.trendFoil() != null});
        template.batchUpdate("""
                INSERT INTO price_evidence (id_product, has_nonfoil, has_foil) VALUES (?,?,?)
                ON CONFLICT(id_product) DO UPDATE SET has_nonfoil = MAX(has_nonfoil, excluded.has_nonfoil),
                                                      has_foil = MAX(has_foil, excluded.has_foil)""", evidence);
    }

    /** Recomputes price_evidence from every stored price (only needed after price_point was edited by hand). */
    public void rebuildEvidence() {
        jdbc.sql("DELETE FROM price_evidence").update();
        jdbc.sql("""
                INSERT INTO price_evidence (id_product, has_nonfoil, has_foil)
                SELECT id_product, MAX(trend IS NOT NULL), MAX(trend_foil IS NOT NULL) FROM price_point GROUP BY id_product""")
                .update();
    }

    /** Raw stored points for one product, oldest first. */
    public List<PricePoint> history(int idProduct, LocalDate from, LocalDate to) {
        return jdbc.sql("""
                SELECT guide_date, low, trend, avg, avg1, avg7, avg30,
                       low_foil, trend_foil, avg_foil, avg1_foil, avg7_foil, avg30_foil
                FROM product_price WHERE id_product = ? AND guide_date BETWEEN ? AND ? ORDER BY guide_date""")
                .params(idProduct, from.toString(), to.toString())
                .query((rs, i) -> new PricePoint(LocalDate.parse(rs.getString(1)), new Long[]{
                        getLong(rs, 2), getLong(rs, 3), getLong(rs, 4), getLong(rs, 5), getLong(rs, 6), getLong(rs, 7),
                        getLong(rs, 8), getLong(rs, 9), getLong(rs, 10), getLong(rs, 11), getLong(rs, 12), getLong(rs, 13)},
                        false))
                .list();
    }

    public Optional<LocalDate> latestDate() {
        return jdbc.sql("SELECT MAX(guide_date) FROM price_snapshot").query(String.class).optional().map(LocalDate::parse);
    }

    /** The latest snapshot date on or before {@code date}. */
    public Optional<LocalDate> dateOnOrBefore(LocalDate date) {
        return jdbc.sql("SELECT MAX(guide_date) FROM price_snapshot WHERE guide_date <= ?").param(date.toString())
                .query(String.class).optional().map(LocalDate::parse);
    }

    public record SnapshotStats(int snapshots, String first, String last) {}

    public SnapshotStats stats() {
        return jdbc.sql("SELECT COUNT(*) AS snapshots, MIN(guide_date) AS first, MAX(guide_date) AS last FROM price_snapshot")
                .query(SnapshotStats.class).single();
    }

    public List<String> snapshotDates() {
        return jdbc.sql("SELECT guide_date FROM price_snapshot ORDER BY guide_date").query(String.class).list();
    }

    private static Long getLong(ResultSet rs, int col) throws SQLException {
        long v = rs.getLong(col);
        return rs.wasNull() ? null : v;
    }
}
