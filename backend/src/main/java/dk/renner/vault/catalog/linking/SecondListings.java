package dk.renner.vault.catalog.linking;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Cardmarket listings of a printing another listing already carries the id of: same card, sold more than once.
 */
public final class SecondListings {
    private final JdbcClient jdbc;
    private final SetRules rules;

    public SecondListings(JdbcClient jdbc, SetRules rules) {
        this.jdbc = jdbc;
        this.rules = rules;
    }

    /** A second Cardmarket listing of a printing that has no other printing with its name in the set. */
    public void linkOtherListingsInSet() {
        jdbc.sql("DROP TABLE IF EXISTS temp.claimed").update();
        jdbc.sql("""
                CREATE TEMP TABLE claimed AS SELECT DISTINCT scryfall_id, id_expansion FROM product
                WHERE link_method = 'CARDMARKET_ID' AND id_expansion IS NOT NULL""").update();
        jdbc.sql("CREATE INDEX temp.idx_claimed ON claimed(scryfall_id, id_expansion)").update();
        jdbc.sql("DROP TABLE IF EXISTS temp.name_count").update();
        jdbc.sql("""
                CREATE TEMP TABLE name_count AS SELECT set_code, match_name AS lname, COUNT(*) AS n FROM scryfall_card
                WHERE kind <> 'ART_SERIES' GROUP BY set_code, match_name""").update();
        jdbc.sql("CREATE INDEX temp.idx_name_count ON name_count(set_code, lname)").update();
        jdbc.sql("""
                UPDATE product SET link_method = 'OTHER_LISTING', match_type = 'EXACT',
                       link_note = 'Scryfall has one ' || product.name || ' in ' || product.set_name || ' (#' || product.collector_number
                           || ') and it already belongs to another Cardmarket listing in this expansion. Cardmarket sells that printing '
                           || 'more than once (a stamp, foil treatment or similar), so this is the same card and art. Prices are for this product.'
                FROM scryfall_card me
                JOIN name_count nc ON nc.set_code = me.set_code AND nc.lname = me.match_name AND nc.n = 1
                WHERE product.link_method = 'SAME_SET' AND me.id = product.scryfall_id
                  AND EXISTS (SELECT 1 FROM claimed c WHERE c.scryfall_id = product.scryfall_id
                              AND c.id_expansion = product.id_expansion)""").update();
        jdbc.sql("DROP TABLE temp.claimed").update();
        jdbc.sql("DROP TABLE temp.name_count").update();
    }

    /**
     * A second Cardmarket listing of a printing: among all Scryfall sets this expansion already links to by id
     * (its anchor set, plus any set it has 3+ id links to: "LotR Holiday Release" spans several), exactly one printing has the name, and another
     * product of the same expansion already carries its Cardmarket id (a stamp, foil treatment or similar).
     */
    public void linkOtherListings() {
        jdbc.sql("DROP TABLE IF EXISTS temp.lsets").update();
        jdbc.sql("""
                CREATE TEMP TABLE lsets AS SELECT id_expansion, set_code FROM product
                WHERE link_method = 'CARDMARKET_ID' AND id_expansion IS NOT NULL
                GROUP BY id_expansion, set_code HAVING COUNT(*) >= 3
                UNION SELECT id_expansion, anchor_set_code FROM cm_expansion WHERE anchor_method = 'LINKED'""").update();
        jdbc.sql("CREATE INDEX temp.idx_lsets ON lsets(id_expansion)").update();
        jdbc.sql("DROP TABLE IF EXISTS temp.sfn").update();
        jdbc.sql("""
                CREATE TEMP TABLE sfn AS SELECT id, set_code, cardmarket_id, match_name AS lname
                FROM scryfall_card WHERE kind <> 'ART_SERIES' AND digital = 0""").update();
        jdbc.sql("CREATE INDEX temp.idx_sfn ON sfn(lname, set_code)").update();
        jdbc.sql("DROP TABLE IF EXISTS temp.other").update();
        jdbc.sql("CREATE TEMP TABLE other AS SELECT p.id_product AS pid, MIN(f.id) AS sid, MIN(f.cardmarket_id) AS cmid, COUNT(*) AS n "
                + "FROM product p JOIN lsets l ON l.id_expansion = p.id_expansion "
                + "JOIN sfn f ON f.set_code = l.set_code AND f.lname = p.base_name "
                + "WHERE p.link_method IN ('SAME_SET', 'NAME_ONLY') GROUP BY p.id_product HAVING COUNT(*) = 1").update();
        jdbc.sql("""
                UPDATE product SET link_method = 'OTHER_LISTING', match_type = 'EXACT', scryfall_id = sc.id, oracle_id = sc.oracle_id,
                       set_name = sc.set_name, set_code = sc.set_code, collector_number = sc.collector_number,
                       rarity = COALESCE(product.rarity, sc.rarity), released_at = sc.released_at,
                       image_normal = sc.image_normal, image_art_crop = sc.image_art_crop,
                       link_note = 'Scryfall has one ' || sc.name || ' in the sets this Cardmarket expansion covers ('
                           || sc.set_name || ' #' || sc.collector_number || '), and it already belongs to another Cardmarket '
                           || 'listing in this expansion. Cardmarket sells that printing more than once (a stamp, foil '
                           || 'treatment or similar), so this is the same card and art. Prices are for this product.'
                FROM other o
                JOIN scryfall_card sc ON sc.id = o.sid
                JOIN product sib ON sib.id_product = o.cmid AND sib.link_method = 'CARDMARKET_ID'
                WHERE product.id_product = o.pid AND sib.id_expansion = product.id_expansion""").update();
        jdbc.sql("DROP TABLE temp.other").update();
        jdbc.sql("DROP TABLE temp.sfn").update();
        jdbc.sql("DROP TABLE temp.lsets").update();
    }

    /**
     * LIST_REPRINT sets: The List (Scryfall set plst) is sold on Cardmarket under several expansions ("The List", "Mystery Booster 2:
     * Reprints from Across Magic's History", ...). A listing that only matched by name in plst, where plst has just one
     * printing of that name and another Cardmarket listing already carries its id, is that printing (you confirmed
     * this, 16 Dec 2026): the printing then has two Cardmarket listings.
     */
    public void linkListReprints() {
        var sets = rules.sets(SetRules.Kind.LIST_REPRINT);
        if (sets.isEmpty()) return;
        jdbc.sql("""
                UPDATE product SET link_method = 'OTHER_LISTING', match_type = 'EXACT',
                       collector_number = me.collector_number,
                       link_note = 'Scryfall''s The List has one ' || me.name || ' (#' || me.collector_number
                           || '), and another Cardmarket listing already carries its id. Cardmarket sells The List under '
                           || 'more than one expansion (such as Mystery Booster 2 reprints), so this is the same card and art. '
                           || 'Prices are for this product.'
                FROM scryfall_card me
                WHERE product.link_method = 'SAME_SET' AND product.set_code IN (:sets) AND me.id = product.scryfall_id
                  AND me.cardmarket_id IS NOT NULL AND me.cardmarket_id <> product.id_product
                  AND (me.set_code, me.match_name) IN (SELECT set_code, match_name FROM scryfall_card
                                                       WHERE set_code IN (:sets)
                                                       GROUP BY set_code, match_name HAVING COUNT(*) = 1)""").param("sets", sets).update();
    }
}
