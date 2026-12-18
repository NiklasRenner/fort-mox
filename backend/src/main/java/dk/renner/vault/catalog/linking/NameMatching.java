package dk.renner.vault.catalog.linking;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Products without a Cardmarket id from Scryfall, matched by name: by collector number, in the anchor set, or anywhere.
 */
public final class NameMatching {
    private final JdbcClient jdbc;

    public NameMatching(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * SQL ORDER BY that ranks a card's printings so the plain, regular-frame paper printing comes first:
     * not digital, not a promo, black border, no showcase/extended/inverted frame, not full art.
     * Used whenever we have to borrow art from another printing, so a promo or special version is never
     * shown with the art of a pricier variant (and vice versa).
     */
    static final String REGULAR_ART_FIRST = " " + """
             image_normal IS NULL, digital, promo,
            COALESCE(border_color, 'black') <> 'black',
            COALESCE(frame_effects, '') LIKE '%showcase%' OR COALESCE(frame_effects, '') LIKE '%extendedart%'
                OR COALESCE(frame_effects, '') LIKE '%inverted%' OR COALESCE(frame_effects, '') LIKE '%etched%',
            full_art,
            released_at DESC""";

    /** Runs the name rules in order; each one takes the products it settles out of temp table pend. */
    public void run() {
        prepareScryfallLookup();
        linkBySameNumber();
        linkInAnchorSet();
        linkByNameOnly();
        jdbc.sql("DROP TABLE IF EXISTS temp.sf").update();
        jdbc.sql("DROP TABLE IF EXISTS temp.pend").update();
    }

    /** Scryfall printings keyed by front-face name, tokens apart (Cardmarket calls them "Angel Token (White 4/4)"). */
    private void prepareScryfallLookup() {
        jdbc.sql("DROP TABLE IF EXISTS temp.sf").update();
        jdbc.sql("""
                CREATE TEMP TABLE sf AS
                SELECT id, oracle_id, set_code, set_name, collector_number, rarity, image_normal, image_art_crop,
                       digital, promo, border_color, frame_effects, full_art, released_at,
                       match_name AS lname, kind = 'TOKEN' AS is_token
                FROM scryfall_card WHERE kind <> 'ART_SERIES'""").update();
        jdbc.sql("CREATE INDEX temp.idx_sf_name ON sf(lname, is_token)").update();

        // What each unlinked product should be compared by
        jdbc.sql("DROP TABLE IF EXISTS temp.pend").update();
        jdbc.sql("""
                CREATE TEMP TABLE pend AS SELECT id_product AS pid, id_expansion AS pexp, collector_number AS pnum,
                       version AS pver, match_name AS plname, token AS ptoken
                FROM product WHERE match_type = 'NONE' AND is_mtg = 1""").update();
        jdbc.sql("CREATE INDEX temp.idx_pend ON pend(pid)").update();
    }

    /**
     * Cardmarket prints a collector number in order files ("... - 5 - Mythic - ..."). When that number and the name
     * pick exactly one printing in the anchor set, it's that printing: Cardmarket just lists it more than once, e.g.
     * the etched foil as its own product. The List numbers cards "XLN-161", so the part after the dash counts too.
     */
    private void linkBySameNumber() {
        jdbc.sql("DROP TABLE IF EXISTS temp.by_number").update();
        jdbc.sql("""
                CREATE TEMP TABLE by_number AS
                SELECT pend.pid, MIN(sf.id) AS id, COUNT(*) AS n, MIN(sf.collector_number) AS collector_number,
                       MIN(pend.pnum) AS pnum
                FROM pend
                JOIN cm_expansion e ON e.id_expansion = pend.pexp AND e.anchor_method = 'LINKED'
                JOIN sf ON sf.lname = pend.plname AND sf.is_token = pend.ptoken
                       AND sf.set_code IN (e.anchor_set_code, 't' || e.anchor_set_code)
                       AND (sf.collector_number = pend.pnum OR sf.collector_number LIKE '%-' || pend.pnum)
                WHERE pend.pnum IS NOT NULL AND pend.pnum <> ''
                GROUP BY pend.pid HAVING COUNT(*) = 1""").update();
        jdbc.sql("""
                UPDATE product SET match_type = 'EXACT', scryfall_id = sc.id, oracle_id = sc.oracle_id,
                       set_name = sc.set_name, set_code = sc.set_code, collector_number = sc.collector_number,
                       rarity = sc.rarity, released_at = sc.released_at,
                       image_normal = sc.image_normal, image_art_crop = sc.image_art_crop, link_method = 'SAME_NUMBER',
                       link_note = 'Cardmarket numbers this #' || b.pnum || ', and that is ' || sc.set_name || ' #'
                           || sc.collector_number || ' on Scryfall. Cardmarket sells it as a separate product'
                           || CASE WHEN ',' || COALESCE(sc.finishes, '') || ',' LIKE '%,etched,%'
                                   THEN ', most likely the etched foil (Scryfall keeps one printing with finishes: '
                                        || REPLACE(sc.finishes, ',', ', ') || ').'
                                   ELSE ' (often a different foil treatment or a reprint run of the same card).' END
                           || ' Prices are for this product.'
                FROM by_number b JOIN scryfall_card sc ON sc.id = b.id
                WHERE product.id_product = b.pid""").update();
        jdbc.sql("DELETE FROM pend WHERE pid IN (SELECT pid FROM by_number)").update();
        jdbc.sql("DROP TABLE temp.by_number").update();
    }

    /**
     * Unlinked products in an anchored expansion take the same card from the anchor set (or its token set).
     * "(V.n)" picks the n-th printing of that name in collector number order.
     */
    private void linkInAnchorSet() {
        jdbc.sql("DROP TABLE IF EXISTS temp.best_in_set").update();
        jdbc.sql("""
                CREATE TEMP TABLE best_in_set AS
                SELECT pid, id, anchor_method, anchor_name, coverage, set_code, set_name, collector_number, rarity,
                       released_at, oracle_id, image_normal, image_art_crop, pexp FROM (
                    SELECT c.*, ROW_NUMBER() OVER (PARTITION BY pid ORDER BY
                               CASE WHEN pver IS NULL THEN 0 ELSE ABS(vrank - pver) END, """ + REGULAR_ART_FIRST + """
                           ) AS rn
                    FROM (SELECT pend.pid, pend.pver, pend.pexp, e.anchor_method, e.anchor_set_name AS anchor_name, e.coverage,
                                 sf.*, ROW_NUMBER() OVER (PARTITION BY pend.pid
                                     ORDER BY CAST(sf.collector_number AS INTEGER), sf.collector_number) AS vrank
                          FROM pend
                          JOIN cm_expansion e ON e.id_expansion = pend.pexp AND e.anchor_set_code IS NOT NULL
                          JOIN sf ON sf.lname = pend.plname AND sf.is_token = pend.ptoken
                                 AND sf.set_code IN (e.anchor_set_code, 't' || e.anchor_set_code)) c)
                WHERE rn = 1""").update();
        jdbc.sql("""
                UPDATE product SET match_type = 'NAME', scryfall_id = b.id, oracle_id = b.oracle_id,
                       image_normal = b.image_normal, image_art_crop = b.image_art_crop, rarity = COALESCE(product.rarity, b.rarity),
                       set_name = CASE WHEN b.anchor_method = 'LINKED' THEN b.set_name ELSE product.set_name END,
                       set_code = CASE WHEN b.anchor_method = 'LINKED' THEN b.set_code END,
                       released_at = CASE WHEN b.anchor_method = 'LINKED' THEN b.released_at END,
                       link_method = CASE WHEN b.anchor_method = 'LINKED' THEN 'SAME_SET' ELSE 'TWIN_SET' END,
                       link_note = CASE WHEN b.anchor_method = 'LINKED'
                           THEN 'Same card in ' || b.anchor_name || ', but Scryfall doesn''t list this exact Cardmarket '
                                || 'product (usually a promo or special version). Art from ' || b.set_name || ' #' || b.collector_number || '.'
                           ELSE 'Cardmarket set #' || b.pexp || ' has the same cards as ' || b.anchor_name || ' ('
                                || CAST(ROUND(b.coverage * 100) AS INTEGER) || '% of its names) but Scryfall has no such set, '
                                || 'so it''s most likely a foreign-language or alternate-border printing. Art from '
                                || b.set_name || ' #' || b.collector_number || '.' END
                FROM best_in_set b WHERE product.id_product = b.pid""").update();
        jdbc.sql("DELETE FROM pend WHERE pid IN (SELECT pid FROM best_in_set)").update();
        jdbc.sql("DROP TABLE temp.best_in_set").update();
    }

    /** Everything else: same name anywhere, the card's regular printing (see REGULAR_ART_FIRST). */
    private void linkByNameOnly() {
        jdbc.sql("DROP TABLE IF EXISTS temp.best_by_name").update();
        jdbc.sql("""
                CREATE TEMP TABLE best_by_name AS
                SELECT lname, is_token, id, oracle_id, image_normal, image_art_crop, set_name, collector_number, rarity FROM (
                    SELECT sf.*, ROW_NUMBER() OVER (PARTITION BY lname, is_token ORDER BY """ + REGULAR_ART_FIRST + """
                           ) AS rn
                    FROM sf)
                WHERE rn = 1""").update();
        jdbc.sql("CREATE UNIQUE INDEX temp.idx_best_by_name ON best_by_name(lname, is_token)").update();
        jdbc.sql("""
                UPDATE product SET match_type = 'NAME', scryfall_id = b.id, oracle_id = b.oracle_id,
                       image_normal = b.image_normal, image_art_crop = b.image_art_crop, rarity = COALESCE(product.rarity, b.rarity),
                       link_method = 'NAME_ONLY',
                       link_note = 'Only the name matched: this Cardmarket expansion couldn''t be tied to a Scryfall set. '
                                   || 'Art from the card''s regular printing (' || b.set_name || ' #' || b.collector_number || ').'
                FROM pend JOIN best_by_name b ON b.lname = pend.plname AND b.is_token = pend.ptoken
                WHERE product.id_product = pend.pid""").update();
        jdbc.sql("""
                UPDATE product SET link_note = 'No Scryfall card has this name.'
                WHERE link_method = 'NONE' AND is_mtg = 1""").update();
        jdbc.sql("DROP TABLE temp.best_by_name").update();
        jdbc.sql("DROP TABLE temp.pend").update();
    }
}
