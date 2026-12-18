package dk.renner.vault.catalog.linking;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * What is hidden from search and lists (never anything you own or bought, except Art Series).
 */
public final class Visibility {
    private final JdbcClient jdbc;

    public Visibility(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void hideArtSeries() {
        jdbc.sql("""
                UPDATE product SET hidden = 1
                WHERE kind = 'ART_SERIES' OR set_name LIKE '%Art Series%'
                   OR scryfall_id IN (SELECT id FROM scryfall_card WHERE kind = 'ART_SERIES')""").update();
    }

    /**
     * Hidden like Art Series: oversized cards, things that aren't cards (codes, filler and summary cards, puzzle
     * cards, anything no Scryfall card is named like) and tokens, emblems and counters. Never a product you own or
     * bought, so nothing disappears from your collection or orders.
     */
    public void hideNonCollectables() {
        jdbc.sql("""
                UPDATE product SET hidden = 1
                WHERE NOT EXISTS (SELECT 1 FROM collection_item ci WHERE ci.id_product = product.id_product)
                  AND NOT EXISTS (SELECT 1 FROM order_line ol WHERE ol.id_product = product.id_product)
                  AND (set_name LIKE '%Oversized%'
                       OR id_expansion IN (SELECT id_expansion FROM cm_expansion
                                           WHERE name LIKE '%Oversized%' OR anchor_set_name LIKE '%Oversized%')
                       OR link_method = 'NONE'
                       OR kind IN ('TOKEN', 'NON_CARD')
                       OR scryfall_id IN (SELECT id FROM scryfall_card WHERE kind = 'TOKEN'))""")
                .update();
    }
}
