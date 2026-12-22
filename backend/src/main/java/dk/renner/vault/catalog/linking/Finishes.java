package dk.renner.vault.catalog.linking;

import dk.renner.vault.catalog.LinkMethod;
import dk.renner.vault.catalog.Treatments;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Finishes and the flags derived from links: foil-only printings, split listings, certain, printing.
 */
public final class Finishes {
    private final JdbcClient jdbc;

    public Finishes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Finishes only where we're sure which printing it is: price display relies on them (product.foil_only, set from
     * them in setFlags, hides Cardmarket's non-foil numbers for foil-only printings).
     */
    public void setFinishes() {
        jdbc.sql("""
                UPDATE product SET finishes = sc.finishes
                FROM scryfall_card sc
                WHERE sc.id = product.scryfall_id AND product.link_method IN """ + LinkMethod.FINISHES_KNOWN)
                .update();
        // A listing settled by its number next to the printing's own listing, where the printing comes etched: the etched one
        jdbc.sql("""
                UPDATE product SET finish = 'etched' FROM scryfall_card sc
                WHERE sc.id = product.scryfall_id AND product.link_method = 'SAME_NUMBER'
                  AND ',' || sc.finishes || ',' LIKE '%,etched,%' AND sc.cardmarket_id IS NOT NULL""").update();
    }

    /**
     * Cardmarket sometimes sells one printing as two listings, one per finish (LotR Holiday Release: V.1 non-foil,
     * V.2 the holiday foil), where Scryfall has a single printing with both finishes. The price guide gives it away:
     * one listing only ever has a non-foil trend, the other only a foil trend. Each listing gets its own finish, so
     * the foil one shows no (meaningless) non-foil prices. Only for second listings we know are the same printing.
     */
    public void splitFinishListings() {
        jdbc.sql("DROP TABLE IF EXISTS temp.split").update();
        jdbc.sql("""
                CREATE TEMP TABLE split AS
                SELECT p.id_product AS pid, p.scryfall_id AS sid,
                       MAX(pp.has_nonfoil) AS has_nonfoil, MAX(pp.has_foil) AS has_foil
                FROM product p JOIN price_evidence pp ON pp.id_product = p.id_product
                WHERE p.hidden = 0 AND p.scryfall_id IN (SELECT scryfall_id FROM product WHERE link_method = 'OTHER_LISTING')
                GROUP BY p.id_product""").update();
        jdbc.sql("""
                DELETE FROM split WHERE sid NOT IN (
                    SELECT s.sid FROM split s JOIN scryfall_card sc ON sc.id = s.sid
                    WHERE ',' || sc.finishes || ',' LIKE '%,nonfoil,%' AND ',' || sc.finishes || ',' LIKE '%,foil,%'
                    GROUP BY s.sid
                    HAVING COUNT(*) = 2 AND (SELECT COUNT(*) FROM product WHERE scryfall_id = s.sid AND hidden = 0) = 2
                       AND SUM(has_nonfoil AND NOT has_foil) = 1 AND SUM(has_foil AND NOT has_nonfoil) = 1)""").update();
        jdbc.sql("""
                UPDATE product SET finishes = CASE WHEN s.has_foil THEN 'foil' ELSE 'nonfoil' END,
                       finish = CASE WHEN s.has_foil THEN COALESCE(sc.foil_treatment, 'foil') ELSE 'nonfoil' END,
                       link_note = COALESCE(link_note || ' ', '') || 'Cardmarket sells the non-foil and the foil of this '
                           || 'printing as separate listings; this is the ' || CASE WHEN s.has_foil THEN """
                           + Treatments.labelSql("sc.foil_treatment") + """
                           ELSE 'non-foil' END
                           || ' one (the price guide only has ' || CASE WHEN s.has_foil THEN 'foil' ELSE 'non-foil' END
                           || ' prices for it).'
                FROM split s JOIN scryfall_card sc ON sc.id = s.sid WHERE product.id_product = s.pid""").update();
        jdbc.sql("DROP TABLE temp.split").update();
    }

    /**
     * Stored flags the rest of the app reads: foil-only, certain, which printing, and what the printing's own listing
     * sells. Rules only set finishes; foil_only follows from them here, once.
     */
    public void setFlags() {
        jdbc.sql("UPDATE product SET foil_only = (finishes IS NOT NULL AND ',' || finishes || ',' NOT LIKE '%,nonfoil,%')")
                .update();
        // the back face and the artist go with the art: none for a listing shown without art (e.g. WITHDRAWN)
        jdbc.sql("""
                UPDATE product SET (image_back, artist) = (SELECT sc.image_back, sc.artist FROM scryfall_card sc
                    WHERE sc.id = product.scryfall_id AND product.image_normal IS NOT NULL)""").update();
        jdbc.sql("UPDATE product SET link_certain = link_method IN " + LinkMethod.CERTAIN
                + ", printing_id = CASE WHEN link_method IN " + LinkMethod.SAME_PRINTING + " THEN scryfall_id END").update();
        // Next to its etched listing, the printing's own listing sells what's left (e.g. just the foil)
        jdbc.sql("""
                UPDATE product SET finish = TRIM(REPLACE(',' || sc.finishes || ',', ',etched,', ','), ',')
                FROM scryfall_card sc
                WHERE sc.id = product.printing_id AND product.finish IS NULL
                  AND TRIM(REPLACE(',' || sc.finishes || ',', ',etched,', ','), ',') IN ('foil', 'nonfoil')
                  AND EXISTS (SELECT 1 FROM product e WHERE e.printing_id = product.printing_id AND e.finish = 'etched')""")
                .update();
        // Which special foil this listing's foil is: its own split-off finish, or the printing's treatment when no
        // other listing sells that treatment separately (then this listing's foil price is the treatment's)
        jdbc.sql("""
                UPDATE product SET foil_treatment = CASE WHEN product.finish = sc.foil_treatment THEN sc.foil_treatment
                    WHEN product.finish IS NULL OR product.finish = 'foil' THEN sc.foil_treatment END
                FROM scryfall_card sc
                WHERE sc.id = product.printing_id AND sc.foil_treatment IS NOT NULL
                  AND (product.finish = sc.foil_treatment
                       OR NOT EXISTS (SELECT 1 FROM product t WHERE t.printing_id = product.printing_id
                                      AND t.finish = sc.foil_treatment))""").update();
    }
}
