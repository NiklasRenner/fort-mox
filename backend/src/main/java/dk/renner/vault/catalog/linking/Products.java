package dk.renner.vault.catalog.linking;

import dk.renner.vault.catalog.CardNames;
import dk.renner.vault.catalog.Treatments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Step 1 of linking: the product rows, your pinned printings, and what CardNames makes of each name.
 */
public final class Products {
    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    public Products(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    /** One row per Cardmarket product we know of (catalog, Scryfall's ids, your orders and collection). */
    public void buildProducts() {
        jdbc.sql("DELETE FROM product").update();
        jdbc.sql("""
                INSERT INTO product (id_product, name, set_name, set_code, collector_number, rarity, released_at,
                    oracle_id, scryfall_id, match_type, image_normal, image_art_crop, is_mtg, id_expansion,
                    link_method, link_note)
                SELECT ids.id_product,
                       COALESCE(sc.name, ol.name, p.name),
                       COALESCE(sc.set_name, ol.expansion),
                       sc.set_code,
                       COALESCE(sc.collector_number, ol.collector_number),
                       COALESCE(sc.rarity, LOWER(ol.rarity)),
                       sc.released_at,
                       sc.oracle_id,
                       sc.id,
                       CASE WHEN sc.id IS NOT NULL THEN 'EXACT' ELSE 'NONE' END,
                       sc.image_normal,
                       sc.image_art_crop,
                       CASE WHEN sc.id IS NOT NULL OR p.id_product IS NOT NULL OR lp.id_product IS NOT NULL THEN 1 ELSE 0 END,
                       p.id_expansion,
                       CASE WHEN sc.id IS NOT NULL THEN 'CARDMARKET_ID' ELSE 'NONE' END,
                       CASE WHEN sc.id IS NOT NULL THEN 'Scryfall lists this exact Cardmarket product.' END
                FROM (SELECT id_product FROM cm_product
                      UNION SELECT cardmarket_id FROM scryfall_card WHERE cardmarket_id IS NOT NULL
                      UNION SELECT id_product FROM order_line WHERE kind = 'SINGLE'
                      UNION SELECT id_product FROM collection_item) ids
                LEFT JOIN cm_product p ON p.id_product = ids.id_product
                LEFT JOIN (SELECT cardmarket_id, MIN(id) AS id FROM scryfall_card
                           WHERE cardmarket_id IS NOT NULL GROUP BY cardmarket_id) m ON m.cardmarket_id = ids.id_product
                LEFT JOIN scryfall_card sc ON sc.id = m.id
                LEFT JOIN (SELECT id_product, MAX(name) AS name, MAX(expansion) AS expansion,
                                  MAX(collector_number) AS collector_number, MAX(rarity) AS rarity
                           FROM order_line GROUP BY id_product) ol ON ol.id_product = ids.id_product
                LEFT JOIN price_evidence lp ON lp.id_product = ids.id_product
                """).update();
    }

    /** Your own picks win over everything except an exact Cardmarket id from Scryfall... and that too, if you say so. */
    public void applyOverrides() {
        jdbc.sql("""
                UPDATE product SET scryfall_id = sc.id, oracle_id = sc.oracle_id, name = sc.name, set_name = sc.set_name,
                       set_code = sc.set_code, collector_number = sc.collector_number, rarity = sc.rarity,
                       released_at = sc.released_at, image_normal = sc.image_normal, image_art_crop = sc.image_art_crop,
                       match_type = 'EXACT', link_method = 'MANUAL',
                       link_note = 'You picked this printing' || COALESCE(': ' || o.note, '.')
                FROM link_override o JOIN scryfall_card sc ON sc.id = o.scryfall_id
                WHERE product.id_product = o.id_product""").update();
    }

    /** Stores what {@link CardNames} makes of each name, so the rules below compare plain columns. */
    public void storeNames() {
        // Scryfall cards: only new ones (a Scryfall download replaces its rows, which clears these)
        var cards = jdbc.sql("SELECT id, name, type_line, layout, promo_types FROM scryfall_card WHERE match_name IS NULL")
                .query((rs, n) -> new Object[]{CardNames.scryfallMatchName(rs.getString("name")),
                        CardNames.scryfallKind(rs.getString("type_line"), rs.getString("layout")).name(),
                        Treatments.foilTreatment(rs.getString("promo_types")), rs.getString("id")})
                .list();
        template.batchUpdate("UPDATE scryfall_card SET match_name = ?, kind = ?, foil_treatment = ? WHERE id = ?", cards);
        var products = jdbc.sql("SELECT id_product, name FROM product")
                .query((rs, n) -> {
                    String name = rs.getString("name");
                    return new Object[]{CardNames.cardmarketMatchName(name), CardNames.cardmarketBase(name),
                            CardNames.version(name), CardNames.isToken(name), CardNames.nameKind(name).name(),
                            rs.getInt("id_product")};
                }).list();
        template.batchUpdate("UPDATE product SET match_name = ?, base_name = ?, version = ?, token = ?, kind = ? WHERE id_product = ?",
                products);
    }
}
