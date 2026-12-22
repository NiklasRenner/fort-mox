package dk.renner.vault.catalog;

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
 * Keeps table card_search: one narrow row per visible MTG product with everything search filters on (product fields
 * plus the Scryfall card's type, text, mana value, colours, identity, legalities). Searching it is ~5-10x faster
 * than joining each product to the wide scryfall_card table. It only changes when products are re-linked or
 * Scryfall data is re-read, so it is rebuilt then (~1.5 s), never per search.
 */
@Component
public class SearchIndex {
    private static final Logger log = LoggerFactory.getLogger(SearchIndex.class);
    /** Bump when the table's contents change meaning: it is then rebuilt at the next start. */
    static final String VERSION = "3";
    static final String STATE_KEY = "search.index";

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final AppState state;
    private final Activity activity;

    public SearchIndex(JdbcClient jdbc, TransactionTemplate tx, AppState state, Activity activity) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.state = state;
        this.activity = activity;
    }

    @EventListener(ProductsRebuiltEvent.class)
    public void onProductsRebuilt() {
        rebuild();
    }

    /** After the linker's startup check (Order 0), which rebuilds through the event above when it re-links. */
    @EventListener(ApplicationReadyEvent.class)
    @Order(5)
    public void onStartup() {
        refreshIfStale();
    }

    /** Rebuilds when products were re-linked or Scryfall data re-read since the last build. */
    public void refreshIfStale() {
        if (!state.get(STATE_KEY).orElse("").equals(stamp())) rebuild();
    }

    private String stamp() {
        return VERSION + ";" + state.get(CardLinker.FINGERPRINT_KEY).orElse("") + ";"
               + state.get(ScryfallSync.STATE_KEY).orElse("");
    }

    public synchronized void rebuild() {
        try (var busy = activity.start("Updating the search index")) {
            long start = System.currentTimeMillis();
            tx.executeWithoutResult(s -> {
                jdbc.sql("DELETE FROM card_search").update();
                jdbc.sql("""
                        INSERT INTO card_search
                        SELECT p.id_product, COALESCE(p.printing_id, p.id_product),
                               ROW_NUMBER() OVER (PARTITION BY COALESCE(p.printing_id, p.id_product)
                                                  ORDER BY %s),
                               p.oracle_id, p.name, p.set_code, p.set_name, p.rarity, p.released_at,
                               p.image_normal IS NOT NULL, p.link_certain,
                               sc.type_line, sc.oracle_text, sc.cmc, sc.colors, sc.color_identity, sc.game_changer,
                               sc.legalities, sc.flavor_name, NULL
                        FROM product p
                        LEFT JOIN scryfall_card sc ON sc.id = p.scryfall_id
                        WHERE p.is_mtg = 1 AND p.hidden = 0""".formatted(
                        CatalogRepository.listingOrder("p."))).update();
                // the card's representative among the listings that show their printing (listing_rank 1)
                jdbc.sql("""
                        UPDATE card_search SET card_rank = r.rank
                        FROM (SELECT id_product, ROW_NUMBER() OVER (PARTITION BY COALESCE(oracle_id, name)
                                     ORDER BY listing_rank = 1 DESC, %s) AS rank
                              FROM card_search) r
                        WHERE r.id_product = card_search.id_product""".formatted(
                        CatalogRepository.representativeOrder(""))).update();
                state.put(STATE_KEY, stamp());
            });
            log.info("Search index rebuilt in {} ms", System.currentTimeMillis() - start);
        }
    }
}
