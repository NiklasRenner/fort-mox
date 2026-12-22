package dk.renner.vault.prices;

import dk.renner.vault.AppTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Which days a change is measured between, what current_price holds, and who counts as a riser or faller. */
class MarketTest extends AppTest {
    @Autowired PriceDates dates;
    @Autowired CurrentPrices current;
    @Autowired MarketMovers movers;

    private void product(int id, String releasedAt, boolean hidden) {
        jdbc.sql("INSERT INTO product (id_product, name, match_type, is_mtg, released_at, hidden) VALUES (?, ?, 'EXACT', 1, ?, ?)")
                .params(id, "Card " + id, releasedAt, hidden ? 1 : 0).update();
        jdbc.sql("INSERT INTO price_evidence (id_product, has_nonfoil, has_foil) VALUES (?, 1, 1)").param(id).update();
    }

    private void price(String day, int id, Integer trend, Integer low, Integer trendFoil) {
        jdbc.sql("INSERT INTO price_point (guide_date, id_product, trend, low, trend_foil) VALUES (?,?,?,?,?)")
                .params(day, id, trend, low, trendFoil).update();
    }

    private void guide(String day) {
        jdbc.sql("INSERT INTO source_file (sha256, file_name, kind, size_bytes, imported_at) VALUES (?, ?, 'PRICE_GUIDE', 1, '2026-01-01')").params(day, day).update();
        jdbc.sql("INSERT INTO price_snapshot (guide_date, created_at, source_file_id, product_count) VALUES (?, ?, (SELECT MAX(id) FROM source_file), 0)").params(day, day).update();
    }

    private static List<Integer> ids(List<MarketMovers.Move> moves) {
        return moves.stream().map(MarketMovers.Move::idProduct).toList();
    }

    @Test
    void datesPricesAndMovers() {
        assertThat(dates.compare(PriceDates.Window.RECENT)).isEqualTo(new PriceDates.Dates("", ""));
        assertThat(movers.movers(0, Era.ALL, false, 10).risers()).isEmpty();

        guide("2026-06-30");
        assertThat(dates.compare(PriceDates.Window.MOVERS).empty()).isTrue(); // one guide: nothing to compare
        guide("2026-05-20");
        guide("2026-06-20");
        assertThat(dates.compare(PriceDates.Window.MOVERS)).isEqualTo(new PriceDates.Dates("2026-06-30", "2026-06-20")); // last one at least 7 days back
        assertThat(dates.compare(PriceDates.Window.RECENT)).isEqualTo(new PriceDates.Dates("2026-06-30", "2026-05-20"));

        product(1, "2015-01-01", false);  // doubles
        product(2, "2015-01-01", false);  // halves
        product(3, "1995-01-01", false);  // old, triples
        product(4, "2015-01-01", true);   // hidden
        product(5, "2015-01-01", false);  // bulk
        for (int id : List.of(1, 2, 3, 4)) price("2026-06-20", id, 1000, 500, 2000);
        price("2026-06-20", 5, 10, 5, null);
        price("2026-06-30", 1, 2000, 500, 1000);
        price("2026-06-30", 2, 500, 400, 4000);
        price("2026-06-30", 3, 1000, 3000, 2000); // the cheapest copy is what it's worth now
        price("2026-06-30", 4, 9000, 500, null);
        price("2026-06-30", 5, 90, 5, null);

        var all = movers.movers(100, Era.ALL, false, 10);
        assertThat(ids(all.risers())).containsExactly(3, 1, 2);
        assertThat(ids(all.fallers())).containsExactly(2, 1, 3);
        assertThat(all.risers().getFirst().changePct()).isEqualTo(200);
        assertThat(ids(movers.movers(0, Era.ALL, false, 1).risers())).containsExactly(5);
        assertThat(ids(movers.movers(100, Era.MODERN, false, 10).risers())).containsExactly(1, 2);
        assertThat(ids(movers.movers(100, Era.PRE_MODERN, false, 10).risers())).containsExactly(3);
        assertThat(ids(movers.movers(100, Era.ALL, true, 10).risers())).containsExactly(2, 3, 1);

        current.refreshIfStale();
        var row = jdbc.sql("SELECT trend, value, value_foil, value_prev, price FROM current_price WHERE id_product = 3").query().singleRow();
        assertThat(row).containsEntry("trend", 1000).containsEntry("value", 3000).containsEntry("value_foil", 2000)
                .containsEntry("value_prev", null).containsEntry("price", 3000);
        // the same dates again: left as it is; a new guide: worked out again
        jdbc.sql("DELETE FROM current_price").update();
        current.refreshIfStale();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM current_price").query(Integer.class).single()).isZero();
        guide("2026-07-01");
        price("2026-07-01", 1, 700, 1, null);
        current.refreshIfStale();
        assertThat(jdbc.sql("SELECT value FROM current_price WHERE id_product = 1").query(Integer.class).single()).isEqualTo(700);
    }
}
