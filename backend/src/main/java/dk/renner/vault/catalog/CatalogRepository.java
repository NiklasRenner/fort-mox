package dk.renner.vault.catalog;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class CatalogRepository {
    private final JdbcClient jdbc;

    public CatalogRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Card fields plus today's prices and values (table current_price, kept by prices.CurrentPrices). */
    static final String SUMMARY_SELECT = """
            SELECT p.id_product, p.name, p.set_name, p.set_code, p.collector_number, p.rarity, p.released_at,
                   p.oracle_id, p.match_type, p.image_normal, p.image_art_crop,
                   cp.trend, cp.trend_foil, cp.low, cp.low_foil, cp.avg7, cp.avg7_foil, cp.trend_prev, cp.trend_foil_prev,
                   cp.value, cp.value_foil, cp.value_prev, cp.value_foil_prev,
                   cp.price, p.link_method, p.link_certain, p.link_note, p.printing_id, p.finish, p.foil_treatment,
                   COALESCE(p.printing_id, p.id_product) AS printing_key,
                   p.image_back
            FROM product p
            LEFT JOIN current_price cp ON cp.id_product = p.id_product
            """;

    public Optional<CardSummary> summary(int idProduct) {
        return jdbc.sql(SUMMARY_SELECT + " WHERE p.id_product = :id")
                .param("id", idProduct)
                .query(CardSummary.class).optional();
    }

    public List<CardSummary> summaries(Collection<Integer> ids) {
        if (ids.isEmpty()) return List.of();
        // hidden products (Art Series) are left out of every list: collection, movers, ...
        return jdbc.sql(SUMMARY_SELECT + " WHERE p.id_product IN (:ids) AND p.hidden = 0")
                .param("ids", ids)
                .query(CardSummary.class).list();
    }

    /**
     * Picks one listing per printing (listings of the same Scryfall printing share printing_key): Scryfall's own
     * listing first, then one that sells every finish. For a SELECT over SUMMARY_SELECT columns, aliased f.
     */
    static String onePerPrinting(String select, String representative) {
        return "SELECT * FROM (SELECT f.*, ROW_NUMBER() OVER (PARTITION BY f.printing_key ORDER BY " + representative
                + ") AS pn FROM (" + select + ") f) WHERE pn = 1";
    }

    static final String LISTING_ORDER = "(f.link_method = 'CARDMARKET_ID') DESC, f.finish IS NOT NULL, f.id_product";

    /** All printings of the same card (same Scryfall oracle id), one listing each, newest first. */
    public List<CardSummary> printings(String oracleId) {
        if (oracleId == null) return List.of();
        String select = SUMMARY_SELECT + " WHERE p.oracle_id = :oracle AND p.is_mtg = 1 AND p.hidden = 0";
        return jdbc.sql(onePerPrinting(select, LISTING_ORDER) + " ORDER BY released_at DESC, id_product")
                .param("oracle", oracleId).query(CardSummary.class).list();
    }

    /** Every Cardmarket listing of one Scryfall printing (usually one; split by finish on some special sets). */
    public List<CardSummary> listings(String printingId) {
        if (printingId == null) return List.of();
        return jdbc.sql(SUMMARY_SELECT + """
                 WHERE p.printing_id = :printing AND p.hidden = 0
                 ORDER BY CASE COALESCE(p.finish, '') WHEN '' THEN 0 WHEN 'nonfoil' THEN 1 WHEN 'foil' THEN 2 WHEN 'etched' THEN 3 ELSE 4 END, p.id_product""")
                .param("printing", printingId).query(CardSummary.class).list();
    }

    /**
     * Name search over every MTG product, with optional filters. Listings of the same printing collapse to one row;
     * {@code unique} collapses further to one row per card (the newest printing that has art; for price sorts, the
     * cheapest printing). Filters apply to printings
     * before collapsing, so "owned" shows each card by a printing you own.
     * Price sorts leave out cards with no price at all (digital-only or too rare to have a trend),
     * instead of listing them as if they cost nothing. Prices are card values (the higher of trend and low); foil-only printings by their foil value.
     */
    public List<CardSummary> search(SearchQuery s) {
        String order = switch (s.sort()) {
            case NAME -> "name COLLATE NOCASE, released_at DESC";
            case PRICE_DESC -> "price DESC";
            case PRICE_ASC -> "price ASC";
            case NEWEST -> "released_at IS NULL, released_at DESC";
            // exact name first, then prefix matches, then the rest
            case RELEVANCE -> "(name = :q COLLATE NOCASE) DESC, (name LIKE :q || '%') DESC, name COLLATE NOCASE, released_at DESC";
        };
        boolean byPrice = s.sort() == SearchQuery.Sort.PRICE_ASC || s.sort() == SearchQuery.Sort.PRICE_DESC;
        String filtered = SUMMARY_SELECT + """
                 WHERE p.is_mtg = 1 AND p.hidden = 0
                   AND (:q = '' OR p.name LIKE '%' || :q || '%')
                   AND (:set = '' OR p.set_name LIKE '%' || :set || '%' OR p.set_code = :set COLLATE NOCASE)
                   AND (:anyRarity OR p.rarity IN (:rarities))
                   AND (:owned = 'ANY'
                        OR (:owned = 'OWNED') = EXISTS (SELECT 1 FROM owned_item ci WHERE ci.id_product = p.id_product))
                   AND (:minPrice IS NULL OR cp.price >= :minPrice)
                   AND (:maxPrice IS NULL OR cp.price <= :maxPrice)
                   AND (:from = '' OR p.released_at >= :from)
                   AND (:to = '' OR p.released_at <= :to)
                """ + (byPrice ? " AND cp.price IS NOT NULL" : "");
        // ties go to a listing we're sure of, then the oldest product id, so results never shuffle between calls
        String representative = (byPrice
                ? "f.price ASC, f.released_at DESC"
                : "(f.image_normal IS NOT NULL) DESC, f.released_at DESC") + ", f.link_certain DESC, f.id_product";
        String perPrinting = onePerPrinting(filtered, byPrice ? "f.price ASC, " + LISTING_ORDER : LISTING_ORDER);
        String sql = s.unique()
                ? "SELECT * FROM (SELECT f.*, ROW_NUMBER() OVER (PARTITION BY COALESCE(f.oracle_id, f.name) "
                  + "ORDER BY " + representative + ") AS rn FROM (" + perPrinting + ") f) "
                  + "WHERE rn = 1 ORDER BY " + order + ", id_product LIMIT :limit OFFSET :offset"
                : "SELECT * FROM (" + perPrinting + ") ORDER BY " + order + ", id_product LIMIT :limit OFFSET :offset";
        return jdbc.sql(sql)
                .param("q", s.q()).param("set", s.set())
                .param("anyRarity", s.rarities().isEmpty())
                .param("rarities", s.rarities().isEmpty() ? List.of("-") : s.rarities())
                .param("owned", s.owned().name())
                .param("minPrice", s.minPrice()).param("maxPrice", s.maxPrice())
                .param("from", s.releasedFrom()).param("to", s.releasedTo())
                .param("limit", s.limit()).param("offset", s.offset())
                .query(CardSummary.class).list();
    }

    /** Full Scryfall details for the card page. */
    public Optional<Map<String, Object>> scryfallDetails(String scryfallId) {
        if (scryfallId == null) return Optional.empty();
        return jdbc.sql("""
                SELECT mana_cost AS manaCost, type_line AS typeLine, oracle_text AS oracleText, flavor_text AS flavorText,
                       artist, image_large AS imageLarge, image_back AS imageBack, finishes, frame_effects AS frameEffects,
                       promo, full_art AS fullArt, scryfall_uri AS scryfallUri, cardmarket_uri AS cardmarketUri,
                       set_name AS setName, collector_number AS collectorNumber,
                       -- the card's printed back, for single-faced cards (Scryfall's back image URL scheme)
                       CASE WHEN image_back IS NULL AND card_back_id IS NOT NULL
                            THEN 'https://backs.scryfall.io/large/' || substr(card_back_id, 1, 1) || '/'
                                 || substr(card_back_id, 2, 1) || '/' || card_back_id || '.jpg' END AS cardBack
                FROM scryfall_card WHERE id = ?""").param(scryfallId).query().listOfRows().stream().findFirst();
    }

    public Optional<String> scryfallIdFor(int idProduct) {
        return jdbc.sql("SELECT scryfall_id FROM product WHERE id_product = ?").param(idProduct)
                .query(String.class).optional();
    }

    public Map<String, Object> counts() {
        return jdbc.sql("""
                SELECT (SELECT COUNT(*) FROM product WHERE is_mtg = 1 AND hidden = 0) AS products,
                       (SELECT COUNT(*) FROM cm_product) AS cardmarketProducts,
                       (SELECT COUNT(*) FROM scryfall_card) AS scryfallCards,
                       (SELECT COUNT(*) FROM purchase_order) AS orders,
                       (SELECT COUNT(*) FROM order_line) AS orderLines,
                       (SELECT COALESCE(SUM(quantity), 0) FROM owned_item) AS collectionCards
                """).query().singleRow();
    }
}
