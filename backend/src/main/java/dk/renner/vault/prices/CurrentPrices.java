package dk.renner.vault.prices;

import dk.renner.vault.catalog.ProductsRebuiltEvent;
import dk.renner.vault.ingest.IngestFinishedEvent;
import dk.renner.vault.shared.Activity;
import dk.renner.vault.shared.AppState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps table current_price: one row per product with its prices and values on the latest price guide and on the
 * guide {@link PriceDates.Window#RECENT} earlier, so card lists and search read a plain row instead of working it
 * out. Everything is copied from the product_price view, where the value and the foil-only rule are defined; this
 * class only picks the two dates.
 */
@Component
public class CurrentPrices {
    private static final Logger log = LoggerFactory.getLogger(CurrentPrices.class);
    /** Stored after each refresh; bump FORMULA when the way current_price is computed changes. */
    static final String STATE_KEY = "current_price.stamp";
    static final String FORMULA = "product_price.value(V26);days=" + PriceDates.Window.RECENT.days;

    private final JdbcClient jdbc;
    private final PriceDates priceDates;
    private final TransactionTemplate tx;
    private final Activity activity;
    private final AppState state;

    public CurrentPrices(JdbcClient jdbc, PriceDates priceDates, TransactionTemplate tx, Activity activity,
                         AppState state) {
        this.jdbc = jdbc;
        this.priceDates = priceDates;
        this.tx = tx;
        this.activity = activity;
        this.state = state;
    }

    /** The dates current_price holds: the latest guide and the one compared with for "recent change". */
    public PriceDates.Dates dates() {
        return priceDates.compare(PriceDates.Window.RECENT);
    }

    /** Runs after every product rebuild, which follows every import (price guides included). */
    @EventListener
    public void onProductsRebuilt(ProductsRebuiltEvent e) {
        refresh();
    }

    /**
     * At startup, and after an import that didn't change the links (a new price guide usually doesn't), no rebuild
     * follows: refresh only when the dates or the formula changed since the last refresh.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(10)
    public void onStartup() {
        refreshIfStale();
    }

    @EventListener
    @Order(10)
    public void onIngestFinished(IngestFinishedEvent e) {
        refreshIfStale();
    }

    public void refreshIfStale() {
        if (!state.get(STATE_KEY).orElse("").equals(stamp(dates()))) refresh();
    }

    private static String stamp(PriceDates.Dates d) {
        return FORMULA + ";" + d.latest() + ";" + d.previous();
    }

    public void refresh() {
        try (var busy = activity.start("Updating current prices")) {
            refreshNow();
        }
    }

    private void refreshNow() {
        long start = System.currentTimeMillis();
        var d = dates();
        tx.executeWithoutResult(s -> {
            jdbc.sql("DELETE FROM current_price").update();
            // One pass over both guides (indexed by date); the view has already applied the foil-only rule
            jdbc.sql("""
                    INSERT INTO current_price (id_product, trend, trend_foil, low, low_foil, avg7, avg7_foil,
                                               trend_prev, trend_foil_prev, value, value_foil, value_prev,
                                               value_foil_prev, price)
                    SELECT *, %s
                    FROM (SELECT id_product,
                                 MAX(CASE WHEN guide_date = :latest   THEN trend END)      AS trend,
                                 MAX(CASE WHEN guide_date = :latest   THEN trend_foil END) AS trend_foil,
                                 MAX(CASE WHEN guide_date = :latest   THEN low END)        AS low,
                                 MAX(CASE WHEN guide_date = :latest   THEN low_foil END)   AS low_foil,
                                 MAX(CASE WHEN guide_date = :latest   THEN avg7 END)       AS avg7,
                                 MAX(CASE WHEN guide_date = :latest   THEN avg7_foil END)  AS avg7_foil,
                                 MAX(CASE WHEN guide_date = :previous THEN trend END)      AS trend_prev,
                                 MAX(CASE WHEN guide_date = :previous THEN trend_foil END) AS trend_foil_prev,
                                 MAX(CASE WHEN guide_date = :latest   THEN value END)      AS value,
                                 MAX(CASE WHEN guide_date = :latest   THEN value_foil END) AS value_foil,
                                 MAX(CASE WHEN guide_date = :previous THEN value END)      AS value_prev,
                                 MAX(CASE WHEN guide_date = :previous THEN value_foil END) AS value_foil_prev
                          FROM product_price
                          WHERE guide_date IN (:latest, :previous)
                          GROUP BY id_product)""".formatted(Valuation.copyValueSql("0", "value", "value_foil")))
                    .param("latest", d.latest()).param("previous", d.previous()).update();
            state.put(STATE_KEY, stamp(d));
        });
        log.info("Current prices refreshed in {} ms", System.currentTimeMillis() - start);
    }
}
