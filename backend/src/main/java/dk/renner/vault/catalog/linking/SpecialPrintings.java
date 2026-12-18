package dk.renner.vault.catalog.linking;

import dk.renner.vault.catalog.Treatments;
import org.springframework.jdbc.core.simple.JdbcClient;


/**
 * Special foils, etched foils and banned cards. Which sets the set-specific ones apply to comes from
 * linking-rules.yaml ({@link SetRules}).
 */
public final class SpecialPrintings {
    private final JdbcClient jdbc;
    private final SetRules rules;

    public SpecialPrintings(JdbcClient jdbc, SetRules rules) {
        this.jdbc = jdbc;
        this.rules = rules;
    }

    /**
     * SPECIAL_FOIL_LISTING sets (an Extras expansion selling a regular card's special foil as its own listing, which
     * Scryfall doesn't list; which foil it is comes from Scryfall's promo_types, see Treatments): a listing we could only match by name, that has only ever had foil prices, and whose printing
     * already has its own Cardmarket listing, is that printing's special foil.
     */
    public void linkSpecialFoils() {
        var sets = rules.sets(SetRules.Kind.SPECIAL_FOIL_LISTING);
        if (sets.isEmpty()) return;
        jdbc.sql("""
                UPDATE product SET link_method = 'SPECIAL_FOIL', match_type = 'EXACT',
                       finish = COALESCE(sc.foil_treatment, 'foil'), finishes = 'foil',
                       link_note = 'The ' || """ + Treatments.labelSql("sc.foil_treatment") + """
                            || ' of ' || product.set_name || ' #' || product.collector_number
                           || ': Cardmarket sells it as its own listing (only ever priced as foil), next to the regular '
                           || 'card''s listing. Scryfall has one printing for both. Prices are for this product.'
                FROM scryfall_card sc
                WHERE sc.id = product.scryfall_id
                  AND product.link_method = 'SAME_SET' AND product.set_code IN (:sets) AND product.hidden = 0
                  AND EXISTS (SELECT 1 FROM price_evidence pp WHERE pp.id_product = product.id_product AND pp.has_foil)
                  AND NOT EXISTS (SELECT 1 FROM price_evidence pp WHERE pp.id_product = product.id_product AND pp.has_nonfoil)
                  AND product.scryfall_id IN (SELECT scryfall_id FROM product
                                              WHERE link_method = 'CARDMARKET_ID' AND set_code IN (:sets))""")
                .param("sets", sets).update();
    }

    /**
     * Scryfall gives a numbered card's special foil its own printing, "83★" next to "83" (Warhammer 40,000 surge
     * foils; you spotted these, 16 Dec 2026), often without a Cardmarket id. An unmatched listing that has only ever
     * had foil prices, the only unmatched listing of its name in its expansion, is that ★ printing when the anchor
     * set has exactly one foil-only ★ printing of the name that no listing claims yet.
     */
    public void linkStarredFoils() {
        jdbc.sql("DROP TABLE IF EXISTS temp.starred").update();
        jdbc.sql("""
                CREATE TEMP TABLE starred AS
                WITH priced AS (
                    SELECT p.id_product AS pid, p.id_expansion AS exp, p.base_name AS bn, p.link_method AS m,
                           MAX(pp.has_nonfoil) AS n, MAX(pp.has_foil) AS f
                    FROM product p JOIN price_evidence pp ON pp.id_product = p.id_product
                    WHERE p.hidden = 0 AND p.is_mtg = 1 GROUP BY p.id_product)
                SELECT u.pid, MIN(sc.id) AS sid FROM priced u
                JOIN cm_expansion e ON e.id_expansion = u.exp
                JOIN scryfall_card sc ON sc.set_code = e.anchor_set_code AND sc.match_name = u.bn
                     AND sc.finishes = 'foil' AND sc.collector_number LIKE '%★'
                     AND NOT EXISTS (SELECT 1 FROM product o WHERE o.scryfall_id = sc.id
                                     AND o.link_method NOT IN ('SAME_SET', 'NAME_ONLY'))
                WHERE u.m IN ('SAME_SET', 'NAME_ONLY') AND u.f AND NOT u.n
                  AND (SELECT COUNT(*) FROM priced y WHERE y.exp = u.exp AND y.bn = u.bn
                       AND y.m IN ('SAME_SET', 'NAME_ONLY')) = 1
                GROUP BY u.pid HAVING COUNT(*) = 1""").update();
        jdbc.sql("""
                UPDATE product SET link_method = 'SPECIAL_FOIL', match_type = 'EXACT', finish = NULL,
                       finishes = 'foil', scryfall_id = sc.id, oracle_id = sc.oracle_id, name = sc.name,
                       set_name = sc.set_name, set_code = sc.set_code, collector_number = sc.collector_number,
                       rarity = COALESCE(product.rarity, sc.rarity), released_at = sc.released_at,
                       image_normal = sc.image_normal, image_art_crop = sc.image_art_crop,
                       link_note = 'Scryfall lists this special foil as its own printing, ' || sc.set_name || ' #'
                           || sc.collector_number || ', without a Cardmarket id; this is the only listing of the card '
                           || 'that fits it (only ever priced as foil). Prices are for this product.'
                FROM starred s JOIN scryfall_card sc ON sc.id = s.sid
                WHERE product.id_product = s.pid""").update();
        jdbc.sql("DROP TABLE temp.starred").update();
    }

    /**
     * SILVER_FOIL_VERSION sets, LotR Holiday Release (expansions anchored to Scryfall's ltr): Cardmarket sells a card's silver foil as its own
     * version next to the non-foil one (Andúril V.1 non-foil #687, V.2 its silver foil; you confirmed this,
     * 16 Dec 2026). Where an expansion has exactly one listing of a name that Scryfall knows and that has only ever
     * had non-foil prices, and exactly one unmatched listing of that name with only foil prices, the second is the
     * silver foil of the first's printing.
     */
    public void linkSilverFoils() {
        if (!priceKinds()) return;
        jdbc.sql("DROP TABLE IF EXISTS temp.silver").update();
        jdbc.sql("""
                CREATE TEMP TABLE silver AS
                SELECT u.pid, MIN(x.pid) AS own, MIN(x.sid) AS sid FROM priced u
                JOIN priced x ON x.exp = u.exp AND x.bn = u.bn AND x.m = 'CARDMARKET_ID' AND x.n AND NOT x.f
                JOIN scryfall_card sc ON sc.id = x.sid AND ',' || sc.finishes || ',' LIKE '%,foil,%'
                WHERE u.m IN ('SAME_SET', 'NAME_ONLY') AND u.f AND NOT u.n
                  AND (SELECT COUNT(*) FROM priced y WHERE y.exp = u.exp AND y.bn = u.bn
                       AND y.m IN ('SAME_SET', 'NAME_ONLY') AND y.f AND NOT y.n) = 1
                GROUP BY u.pid HAVING COUNT(*) = 1""").update();
        jdbc.sql("""
                UPDATE product SET link_method = 'SPECIAL_FOIL', match_type = 'EXACT', finish = COALESCE(sc.foil_treatment, 'foil'),
                       finishes = 'foil', scryfall_id = sc.id, oracle_id = sc.oracle_id, name = sc.name,
                       set_name = sc.set_name, set_code = sc.set_code, collector_number = sc.collector_number,
                       rarity = COALESCE(product.rarity, sc.rarity), released_at = sc.released_at,
                       image_normal = sc.image_normal, image_art_crop = sc.image_art_crop,
                       link_note = 'The ' || """ + Treatments.labelSql("sc.foil_treatment") + """
                           || ' of ' || sc.set_name || ' #' || sc.collector_number || ': Cardmarket sells it '
                           || 'as its own version (only ever priced as foil) next to the non-foil one. Scryfall has one '
                           || 'printing for both. Prices are for this product.'
                FROM silver s JOIN scryfall_card sc ON sc.id = s.sid
                WHERE product.id_product = s.pid""").update();
        jdbc.sql("UPDATE product SET finish = 'nonfoil' WHERE id_product IN (SELECT own FROM silver)").update();
        jdbc.sql("DROP TABLE temp.silver").update();
        jdbc.sql("DROP TABLE temp.priced").update();
    }

    /**
     * The other way round, also LotR Holiday Release: Scryfall's link points at the silver foil listing (a scroll
     * showcase printing, foil treatment silverfoil, sold non-foil too), and the unmatched listing next to it, priced
     * as non-foil, is that printing's non-foil (you spotted these, 16 Dec 2026). Taken when the expansion has exactly
     * one unmatched listing of the name and exactly one such silver foil listing, whose printing has no other listing.
     */
    public void linkSilverFoilSiblings() {
        if (!priceKinds()) return;
        jdbc.sql("DROP TABLE IF EXISTS temp.plain").update();
        jdbc.sql("""
                CREATE TEMP TABLE plain AS
                SELECT u.pid, MIN(x.pid) AS own, MIN(x.sid) AS sid FROM priced u
                JOIN priced x ON x.exp = u.exp AND x.bn = u.bn AND x.m = 'CARDMARKET_ID' AND x.f
                JOIN scryfall_card sc ON sc.id = x.sid AND sc.foil_treatment = 'silverfoil'
                                     AND ',' || sc.finishes || ',' LIKE '%,nonfoil,%'
                WHERE u.m IN ('SAME_SET', 'NAME_ONLY') AND u.n
                  AND (SELECT COUNT(*) FROM priced y WHERE y.exp = u.exp AND y.bn = u.bn
                       AND y.m IN ('SAME_SET', 'NAME_ONLY')) = 1
                  AND NOT EXISTS (SELECT 1 FROM product o WHERE o.scryfall_id = x.sid AND o.id_product <> x.pid)
                GROUP BY u.pid HAVING COUNT(*) = 1""").update();
        jdbc.sql("""
                UPDATE product SET link_method = 'OTHER_LISTING', match_type = 'EXACT', finish = 'nonfoil',
                       finishes = 'nonfoil', scryfall_id = sc.id, oracle_id = sc.oracle_id, name = sc.name,
                       set_name = sc.set_name, set_code = sc.set_code, collector_number = sc.collector_number,
                       rarity = COALESCE(product.rarity, sc.rarity), released_at = sc.released_at,
                       image_normal = sc.image_normal, image_art_crop = sc.image_art_crop,
                       link_note = 'The non-foil of ' || sc.set_name || ' #' || sc.collector_number || ': Cardmarket sells '
                           || 'it as its own version next to the silver foil one, which Scryfall links. Prices are for this product.'
                FROM plain s JOIN scryfall_card sc ON sc.id = s.sid
                WHERE product.id_product = s.pid""").update();
        jdbc.sql("UPDATE product SET finish = 'silverfoil' WHERE id_product IN (SELECT own FROM plain)").update();
        jdbc.sql("DROP TABLE temp.plain").update();
        jdbc.sql("DROP TABLE temp.priced").update();
    }

    /**
     * temp.priced: for each listing in expansions anchored to a SILVER_FOIL_VERSION set, whether it ever had non-foil
     * (n) / foil (f) prices. False (and no table) when no set has that rule.
     */
    private boolean priceKinds() {
        var sets = rules.sets(SetRules.Kind.SILVER_FOIL_VERSION);
        if (sets.isEmpty()) return false;
        jdbc.sql("DROP TABLE IF EXISTS temp.priced").update();
        jdbc.sql("""
                CREATE TEMP TABLE priced AS
                SELECT p.id_product AS pid, p.id_expansion AS exp, p.base_name AS bn, p.link_method AS m, p.scryfall_id AS sid,
                       MAX(pp.has_nonfoil) AS n, MAX(pp.has_foil) AS f
                FROM product p JOIN price_evidence pp ON pp.id_product = p.id_product
                JOIN cm_expansion e ON e.id_expansion = p.id_expansion AND e.anchor_set_code IN (:sets)
                WHERE p.hidden = 0 AND p.is_mtg = 1
                GROUP BY p.id_product""").param("sets", sets).update();
        return true;
    }

    /**
     * ETCHED_LISTING sets (Modern Horizons 2 retro frames, Mystical Archive): Cardmarket sells a printing's etched
     * foil as its own listing, which Scryfall doesn't carry. Per Cardmarket expansion and card name, the unmatched
     * listings pair up, in product id order, with the expansion's exactly linked printings that have an etched
     * finish and no etched listing yet, in collector number order, when the counts are equal. (Mystical Archive:
     * V.3 English etched goes with V.1 English, V.4 Japanese etched with V.2 Japanese.)
     */
    public void linkEtchedListings() {
        for (SetRules.Rule rule : rules.of(SetRules.Kind.ETCHED_LISTING)) linkEtchedListings(rule);
    }

    private void linkEtchedListings(SetRules.Rule rule) {
        jdbc.sql("DROP TABLE IF EXISTS temp.etched").update();
        jdbc.sql("""
                CREATE TEMP TABLE etched AS
                WITH unmatched AS (
                    SELECT id_product, id_expansion, name,
                           ROW_NUMBER() OVER (PARTITION BY id_expansion, name ORDER BY id_product) AS k,
                           COUNT(*) OVER (PARTITION BY id_expansion, name) AS n
                    FROM product WHERE link_method = 'SAME_SET' AND hidden = 0),
                etched_printings AS (
                    SELECT p.id_expansion, p.name, sc.id AS sid,
                           ROW_NUMBER() OVER (PARTITION BY p.id_expansion, p.name
                                              ORDER BY CAST(sc.collector_number AS INTEGER), sc.collector_number) AS k,
                           COUNT(*) OVER (PARTITION BY p.id_expansion, p.name) AS n
                    FROM product p JOIN scryfall_card sc ON sc.id = p.scryfall_id
                    WHERE p.link_method = 'CARDMARKET_ID' AND p.hidden = 0 AND sc.set_code IN (:sets)
                      AND (',' || sc.finishes || ',') LIKE '%,etched,%'
                      AND NOT EXISTS (SELECT 1 FROM product o WHERE o.scryfall_id = sc.id AND o.finish = 'etched'))
                SELECT u.id_product AS pid, e.sid FROM unmatched u
                JOIN etched_printings e ON e.id_expansion = u.id_expansion AND e.name = u.name AND e.k = u.k AND e.n = u.n""")
                .param("sets", rule.sets()).update();
        jdbc.sql("""
                UPDATE product SET link_method = 'SPECIAL_FOIL', match_type = 'EXACT', finish = 'etched',
                       finishes = 'etched', scryfall_id = sc.id, oracle_id = sc.oracle_id,
                       collector_number = sc.collector_number, image_normal = sc.image_normal, image_art_crop = sc.image_art_crop,
                       link_note = 'The etched foil of ' || sc.set_name || ' #' || sc.collector_number
                           || '. Cardmarket sells it as its own listing; Scryfall has one printing with all three finishes. '
                           || :note || 'Prices are for this product.'
                FROM etched a JOIN scryfall_card sc ON sc.id = a.sid
                WHERE product.id_product = a.pid""").param("note", rule.note() == null ? "" : rule.note().strip() + " ").update();
        jdbc.sql("DROP TABLE temp.etched").update();
    }

    /** linking-rules.yaml "withdrawn": banned in 2020 for racist depictions; Scryfall leaves out their shop links too. */
    public void withdrawBannedCards() {
        if (rules.withdrawn().isEmpty()) return;
        jdbc.sql("UPDATE product SET link_method = 'WITHDRAWN', match_type = 'NONE', scryfall_id = NULL, image_normal = NULL, "
                        + "image_art_crop = NULL, link_note = 'One of the seven cards Wizards of the Coast banned in 2020 for racist "
                        + "and culturally offensive content. Kept in your collection and priced, but shown without art or a Scryfall link.' "
                        + "WHERE base_name IN (:names)")
                .param("names", rules.withdrawn()).update();
    }
}
