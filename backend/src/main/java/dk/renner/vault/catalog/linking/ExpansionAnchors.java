package dk.renner.vault.catalog.linking;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Ties each Cardmarket expansion to a Scryfall set (table cm_expansion), the basis for matching by name.
 */
public final class ExpansionAnchors {
    private final JdbcClient jdbc;

    public ExpansionAnchors(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Gives every Cardmarket expansion a Scryfall set to reason with (table cm_expansion):
     * LINKED when its products carry Scryfall's Cardmarket ids (the most common set wins), otherwise SAME_CARDS
     * when at least 90% of its (10 or more) card names are in one Scryfall set that it covers at least 30% of;
     * among equally good sets the oldest wins, since reprint variants copy the original.
     */
    public void anchorExpansions() {
        jdbc.sql("DELETE FROM cm_expansion").update();
        jdbc.sql("""
                INSERT INTO cm_expansion (id_expansion, products, exact)
                SELECT id_expansion, COUNT(*), SUM(link_method = 'CARDMARKET_ID') FROM product
                WHERE id_expansion IS NOT NULL AND is_mtg = 1 GROUP BY id_expansion""").update();
        jdbc.sql("""
                UPDATE cm_expansion SET anchor_set_code = x.set_code, anchor_set_name = x.set_name, anchor_method = 'LINKED',
                       coverage = ROUND(x.n * 1.0 / cm_expansion.products, 3)
                FROM (SELECT id_expansion, set_code, set_name, n FROM (
                          SELECT id_expansion, set_code, set_name, COUNT(*) AS n,
                                 ROW_NUMBER() OVER (PARTITION BY id_expansion ORDER BY COUNT(*) DESC) AS rn
                          FROM product WHERE link_method = 'CARDMARKET_ID' AND id_expansion IS NOT NULL
                          GROUP BY id_expansion, set_code, set_name)
                      WHERE rn = 1) x
                WHERE cm_expansion.id_expansion = x.id_expansion""").update();
        // Cardmarket's own expansion name, from your order files ("Revised", "Fourth Edition: Black Bordered", ...)
        jdbc.sql("""
                UPDATE cm_expansion SET name = x.expansion
                FROM (SELECT id_expansion, expansion FROM (
                          SELECT cp.id_expansion, l.expansion,
                                 ROW_NUMBER() OVER (PARTITION BY cp.id_expansion ORDER BY COUNT(*) DESC) AS rn
                          FROM order_line l JOIN cm_product cp ON cp.id_product = l.id_product
                          WHERE l.expansion IS NOT NULL GROUP BY cp.id_expansion, l.expansion)
                      WHERE rn = 1) x
                WHERE cm_expansion.id_expansion = x.id_expansion""").update();

        jdbc.sql("DROP TABLE IF EXISTS temp.exp_names").update();
        jdbc.sql("""
                CREATE TEMP TABLE exp_names AS SELECT DISTINCT p.id_expansion, p.base_name AS lname
                FROM product p JOIN cm_product cp ON cp.id_product = p.id_product
                JOIN cm_expansion e ON e.id_expansion = p.id_expansion
                WHERE e.anchor_method IS NULL""").update();
        jdbc.sql("DROP TABLE IF EXISTS temp.set_names").update();
        jdbc.sql("""
                CREATE TEMP TABLE set_names AS
                SELECT DISTINCT set_code, match_name AS lname
                FROM scryfall_card WHERE kind <> 'ART_SERIES' AND digital = 0""").update();
        jdbc.sql("CREATE INDEX temp.idx_set_names ON set_names(lname)").update();
        jdbc.sql("""
                UPDATE cm_expansion SET anchor_set_code = x.set_code, anchor_set_name = x.set_name,
                       anchor_method = 'SAME_CARDS', coverage = x.coverage
                FROM (SELECT id_expansion, set_code, set_name, coverage FROM (
                          SELECT o.id_expansion, o.set_code, st.set_name, ROUND(o.n * 1.0 / es.size, 3) AS coverage,
                                 ROW_NUMBER() OVER (PARTITION BY o.id_expansion
                                                    ORDER BY o.n * 1.0 / es.size DESC, st.released_at, o.set_code) AS rn
                          FROM (SELECT en.id_expansion, sn.set_code, COUNT(*) AS n
                                FROM exp_names en JOIN set_names sn ON sn.lname = en.lname
                                GROUP BY en.id_expansion, sn.set_code) o
                          JOIN (SELECT id_expansion, COUNT(*) AS size FROM exp_names GROUP BY id_expansion) es
                               ON es.id_expansion = o.id_expansion
                          JOIN (SELECT set_code, COUNT(*) AS size FROM set_names GROUP BY set_code) ss ON ss.set_code = o.set_code
                          JOIN (SELECT set_code, MIN(set_name) AS set_name, MIN(released_at) AS released_at
                                FROM scryfall_card GROUP BY set_code) st ON st.set_code = o.set_code
                          WHERE es.size >= 10 AND o.n >= 0.9 * es.size AND o.n >= 0.3 * ss.size)
                      WHERE rn = 1) x
                WHERE cm_expansion.id_expansion = x.id_expansion""").update();
        jdbc.sql("DROP TABLE temp.exp_names").update();
        jdbc.sql("DROP TABLE temp.set_names").update();
    }

    /** Products still without a set name get their expansion's: Cardmarket's own name, else the anchor set's. */
    public void nameExpansions() {
        jdbc.sql("""
                UPDATE product SET set_name = CASE WHEN e.anchor_method = 'SAME_CARDS' AND e.name IS NULL
                                                   THEN e.anchor_set_name || ' (other printing)'
                                                   ELSE COALESCE(e.name, e.anchor_set_name) END
                FROM cm_expansion e
                WHERE product.id_expansion = e.id_expansion AND product.set_name IS NULL""").update();
    }
}
