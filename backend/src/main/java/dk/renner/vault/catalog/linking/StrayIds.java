package dk.renner.vault.catalog.linking;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Scryfall's Cardmarket ids are almost always right, but a few point at a listing in the wrong expansion: Scryfall
 * gives Revised Forest #305 the id of a gold-bordered World Championship deck Forest. A gold-bordered tournament card
 * can never be a printing of a set that isn't gold-bordered, so such links are dropped, the listing is matched by name
 * in its own expansion, and the printing it held goes back to its own expansion's listings.
 */
public final class StrayIds {
    private final JdbcClient jdbc;

    public StrayIds(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * After anchoring: a listing in an expansion anchored to a gold-bordered set (World Championship decks, Pro Tour
     * Collector Set) that Scryfall's id ties to a printing that isn't gold-bordered loses that link. The dropped links
     * stay in temp table stray for {@link #giveBackFreedPrintings()} and {@link #explainDroppedIds()}.
     */
    public void dropStrayIds() {
        jdbc.sql("DROP TABLE IF EXISTS temp.stray").update();
        jdbc.sql("""
                CREATE TEMP TABLE stray AS
                SELECT p.id_product, p.id_expansion, sc.id AS scryfall_id, sc.set_name, sc.collector_number
                FROM product p
                JOIN cm_expansion e ON e.id_expansion = p.id_expansion AND e.anchor_method = 'LINKED'
                JOIN scryfall_card sc ON sc.id = p.scryfall_id
                WHERE p.link_method = 'CARDMARKET_ID' AND sc.set_code <> e.anchor_set_code
                  AND COALESCE(sc.border_color, '') <> 'gold'
                  AND e.anchor_set_code IN (SELECT set_code FROM scryfall_card GROUP BY set_code
                                            HAVING MIN(COALESCE(border_color, '')) = 'gold' AND MAX(border_color) = 'gold')""").update();
        jdbc.sql("""
                UPDATE product SET scryfall_id = NULL, oracle_id = NULL, set_code = NULL, set_name = NULL, released_at = NULL,
                       image_normal = NULL, image_art_crop = NULL, match_type = 'NONE', link_method = 'NONE', link_note = NULL,
                       collector_number = (SELECT MAX(l.collector_number) FROM order_line l WHERE l.id_product = product.id_product),
                       rarity = (SELECT LOWER(MAX(l.rarity)) FROM order_line l WHERE l.id_product = product.id_product)
                WHERE id_product IN (SELECT id_product FROM stray)""").update();
        jdbc.sql("""
                UPDATE cm_expansion SET exact = exact - (SELECT COUNT(*) FROM stray s WHERE s.id_expansion = cm_expansion.id_expansion)
                WHERE id_expansion IN (SELECT id_expansion FROM stray)""").update();
    }

    /**
     * After name matching: a printing a dropped link held is free again. When exactly one expansion anchored to its set
     * has listings of that name that matched by name only, and as many as the set has free printings of the name,
     * they pair up: listings in Cardmarket product id order, printings in collector number order (Revised Forest:
     * 5812 holds #304 by id, so 5813 and 5814 take #305 and #306).
     */
    public void giveBackFreedPrintings() {
        jdbc.sql("DROP TABLE IF EXISTS temp.free").update();
        jdbc.sql("""
                CREATE TEMP TABLE free AS
                SELECT sc.id, sc.set_code, sc.match_name AS lname,
                       ROW_NUMBER() OVER w AS rn, COUNT(*) OVER (PARTITION BY sc.set_code, sc.match_name) AS n
                FROM (SELECT DISTINCT f.set_code, f.match_name FROM stray s JOIN scryfall_card f ON f.id = s.scryfall_id) fn
                CROSS JOIN scryfall_card sc ON sc.set_code = fn.set_code AND sc.match_name = fn.match_name
                WHERE sc.kind <> 'ART_SERIES' AND sc.digital = 0
                  AND sc.id NOT IN (SELECT scryfall_id FROM product WHERE scryfall_id IS NOT NULL
                                    AND link_method IN ('CARDMARKET_ID', 'MANUAL', 'SAME_NUMBER'))
                WINDOW w AS (PARTITION BY sc.set_code, sc.match_name
                             ORDER BY CAST(sc.collector_number AS INTEGER), sc.collector_number)""").update();
        jdbc.sql("DROP TABLE IF EXISTS temp.waiting").update();
        jdbc.sql("""
                CREATE TEMP TABLE waiting AS
                SELECT p.id_product, e.anchor_set_code AS set_code, p.match_name AS lname,
                       ROW_NUMBER() OVER w AS rn, COUNT(*) OVER (PARTITION BY e.anchor_set_code, p.match_name) AS n,
                       MIN(p.id_expansion) OVER (PARTITION BY e.anchor_set_code, p.match_name)
                           = MAX(p.id_expansion) OVER (PARTITION BY e.anchor_set_code, p.match_name) AS one_expansion
                FROM product p JOIN cm_expansion e ON e.id_expansion = p.id_expansion AND e.anchor_method = 'LINKED'
                WHERE p.link_method = 'SAME_SET' AND p.version IS NULL AND p.token = 0
                  AND EXISTS (SELECT 1 FROM free f WHERE f.set_code = e.anchor_set_code AND f.lname = p.match_name)
                WINDOW w AS (PARTITION BY e.anchor_set_code, p.match_name ORDER BY p.id_product)""").update();
        jdbc.sql("""
                UPDATE product SET scryfall_id = sc.id, oracle_id = sc.oracle_id, name = sc.name, set_name = sc.set_name,
                       set_code = sc.set_code, collector_number = sc.collector_number, rarity = sc.rarity,
                       released_at = sc.released_at, image_normal = sc.image_normal, image_art_crop = sc.image_art_crop,
                       match_type = 'EXACT', link_method = 'FREED_PRINTING',
                       link_note = 'Scryfall gives the Cardmarket id of some ' || sc.name || ' printings in ' || sc.set_name
                           || ' to listings in another expansion by mistake. The ' || w.n || ' listings of ' || sc.name
                           || ' here without an id take the ' || w.n || ' printings left over, in Cardmarket''s product order'
                           || CASE WHEN w.n > 1 THEN ' (which listing is which printing is a best guess).' ELSE '.' END
                FROM waiting w
                JOIN free f ON f.set_code = w.set_code AND f.lname = w.lname AND f.rn = w.rn AND f.n = w.n
                JOIN scryfall_card sc ON sc.id = f.id
                WHERE product.id_product = w.id_product AND w.one_expansion""").update();
        jdbc.sql("DROP TABLE temp.free").update();
        jdbc.sql("DROP TABLE temp.waiting").update();
    }

    /** Last of all (later rules rewrite notes): says on each listing whose link was dropped why Scryfall's isn't used. */
    public void explainDroppedIds() {
        jdbc.sql("""
                UPDATE product SET link_note = COALESCE(link_note || ' ', '') || 'Scryfall gives this listing''s Cardmarket id to '
                           || s.set_name || ' #' || s.collector_number || ', but a gold-bordered tournament card can''t be that printing.'
                FROM stray s WHERE product.id_product = s.id_product""").update();
        jdbc.sql("DROP TABLE temp.stray").update();
    }
}
