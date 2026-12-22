package dk.renner.vault.catalog;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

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
                   p.image_back, p.artist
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

    /** Which listing shows a printing; {@code t} is the table alias with its dot, or "". */
    static String listingOrder(String t) {
        return "(%1$slink_method = 'CARDMARKET_ID') DESC, %1$sfinish IS NOT NULL, %1$sid_product".formatted(t);
    }

    /** Which printing shows a card in "one per card": the newest with art, a link we're sure of, the oldest id. */
    static String representativeOrder(String t) {
        return "%1$shas_image DESC, %1$sreleased_at DESC, %1$slink_certain DESC, %1$sid_product".formatted(t);
    }

    /**
     * Terms that say the same for every printing of a card (they read the Scryfall card or what you own of it), so
     * "one per card" can filter the card's representative row (card_search.card_rank 1) alone. Not name (a
     * printing's flavor_name differs), set, rarity, year, price or copies of a listing.
     */
    private static final Set<CardQuery.Field> CARD_FIELDS = EnumSet.of(
            CardQuery.Field.TYPE, CardQuery.Field.TEXT, CardQuery.Field.MANA_VALUE, CardQuery.Field.COLOR,
            CardQuery.Field.IDENTITY, CardQuery.Field.FUNCTION, CardQuery.Field.LEGAL, CardQuery.Field.BANNED,
            CardQuery.Field.RESTRICTED, CardQuery.Field.GAME_CHANGER, CardQuery.Field.OWNED_CARD);

    /** All printings of the same card (same Scryfall oracle id), one listing each, newest first. */
    public List<CardSummary> printings(String oracleId) {
        if (oracleId == null) return List.of();
        String select = SUMMARY_SELECT + " WHERE p.oracle_id = :oracle AND p.is_mtg = 1 AND p.hidden = 0";
        return jdbc.sql(onePerPrinting(select, listingOrder("f.")) + " ORDER BY released_at DESC, id_product")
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
     * Search over every MTG product: the query language of {@link CardQuery} in {@code q}, which carries every
     * filter. Listings of the same printing collapse to one row; {@code unique} collapses further to one row per card
     * (the newest printing that has art; for price sorts, the cheapest printing). Filters apply to printings before
     * collapsing, so "owned" shows each card by a printing you own.
     * Price sorts leave out cards with no price at all (digital-only or too rare to have a trend), instead of listing
     * them as if they cost nothing. Prices are card values (the higher of trend and low); foil-only printings by their
     * foil value.
     */
    public SearchResult search(SearchQuery s) {
        Map<String, Object> params = new HashMap<>();
        List<Integer> ids = new ArrayList<>();
        int[] count = {0};
        jdbc.sql(searchSql(s, params, false)).params(params).query((rs, n) -> {
            ids.add(rs.getInt(1));
            count[0] = rs.getInt(2);
            return null;
        }).list();
        // a page past the end has no row to carry the count
        if (ids.isEmpty() && s.offset() > 0) count[0] = jdbc.sql(searchSql(s, params, true)).params(params).query(Integer.class).single();
        // the page is chosen on the narrow search table; only its rows get the full summary
        Map<Integer, CardSummary> byId = new HashMap<>();
        for (CardSummary c : summaries(ids)) byId.put(c.idProduct(), c);
        return new SearchResult(ids.stream().map(byId::get).filter(Objects::nonNull).toList(), count[0]);
    }

    /** One page of a search, and how many rows it finds in all: cards, or printings when not {@code unique}. */
    public record SearchResult(List<CardSummary> cards, int count) {}

    /**
     * Runs on table card_search (alias p, kept by SearchIndex), never on product + scryfall_card: those rows are wide
     * and the per-row join was most of the cost. Each printing is shown by its listing_rank 1 listing, so most
     * searches filter on that row alone and skip a per-printing pass. Filters that differ between listings of one
     * printing (owned, price) and price sorts still look at every listing and pick one per printing afterwards.
     */
    private static String searchSql(SearchQuery s, Map<String, Object> params, boolean count) {
        CardQuery query = CardQuery.parse(s.q());
        String terms = termsSql(query, params);
        boolean byPrice = s.sort() == SearchQuery.Sort.PRICE_ASC || s.sort() == SearchQuery.Sort.PRICE_DESC;
        boolean needsPrice = byPrice || query.uses(CardQuery.Field.PRICE);
        boolean perListing = needsPrice || query.uses(CardQuery.Field.OWNED) || query.uses(CardQuery.Field.COPIES);
        // best match first: the exact name, then names starting with the words, then a word in the name starting so
        String name = query.requiredName();
        if (!name.isEmpty()) params.put("bestName", name);
        String bestMatch = name.isEmpty() ? "" : "lower(name) = :bestName DESC, lower(name) LIKE :bestName || '%' DESC, "
                + "lower(name) LIKE '% ' || :bestName || '%' DESC, ";
        String order = switch (s.sort()) {
            case NAME -> bestMatch + "name COLLATE NOCASE, released_at DESC";
            case PRICE_DESC -> "price DESC";
            case PRICE_ASC -> "price ASC";
            case NEWEST -> "released_at IS NULL, released_at DESC";
            case SET -> "set_name IS NULL, set_name COLLATE NOCASE, name COLLATE NOCASE";
        };
        String filtered = "SELECT p.id_product, p.printing_key, p.listing_rank, p.oracle_id, p.name, p.released_at, "
                + "p.has_image, p.link_certain, p.set_name, " + (needsPrice ? "cp.price" : "NULL AS price") + " FROM card_search p"
                + (needsPrice ? " LEFT JOIN current_price cp ON cp.id_product = p.id_product" : "")
                + " WHERE 1" + terms + (byPrice ? " AND cp.price IS NOT NULL" : "") + (perListing ? "" : " AND p.listing_rank = 1");
        String perPrinting = !perListing ? filtered
                : "SELECT * FROM (SELECT f.*, ROW_NUMBER() OVER (PARTITION BY f.printing_key ORDER BY "
                  + (byPrice ? "f.price ASC, " : "") + "f.listing_rank) AS pn FROM (" + filtered + ") f) WHERE pn = 1";
        // ties go to a listing we're sure of, then the oldest product id, so results never shuffle between calls
        // deck:x shows each card by the printing the deck names (when Cardmarket lists it), then as usual
        List<String> decks = query.requiredDecks();
        String deckFirst = decks.isEmpty() ? "" : "(" + namedByDeck("f.printing_key") + ") DESC, ";
        if (!decks.isEmpty()) params.put("deckShown", decks.getFirst());
        String representative = deckFirst + (byPrice ? "f.price ASC, f.released_at DESC, f.link_certain DESC, f.id_product"
                : representativeOrder("f."));
        // card fields alone keep or drop every printing of a card together, so its precomputed representative is it
        boolean cardRows = s.unique() && !perListing && decks.isEmpty()
                && query.terms().stream().allMatch(t -> CARD_FIELDS.contains(t.field()));
        String rows = cardRows ? filtered + " AND p.card_rank = 1"
                : s.unique()
                ? "SELECT * FROM (SELECT f.*, ROW_NUMBER() OVER (PARTITION BY COALESCE(f.oracle_id, f.name) "
                  + "ORDER BY " + representative + ") AS rn FROM (" + perPrinting + ") f) WHERE rn = 1"
                : perPrinting;
        params.put("limit", s.limit());
        params.put("offset", s.offset());
        return count ? "SELECT COUNT(*) FROM (" + rows + ")"
                // the count is taken before LIMIT, in the same pass as the page
                : "SELECT id_product, COUNT(*) OVER () FROM (" + rows + ") ORDER BY " + order + ", id_product LIMIT :limit OFFSET :offset";
    }

    /**
     * The owned listings matching a query, for the Cards page's Owned view.
     * @param ids       every owned listing (product id) that matches, unordered and not collapsed per printing: the
     *                  collection view groups by listing and finish itself. Owned products that search doesn't index
     *                  (hidden, not MTG) never match.
     * @param preferred those of them in the printing a deck: term's deck names, which "one per card" then shows the
     *                  card by (as the catalogue does); empty without a deck: term
     */
    public record OwnedMatches(List<Integer> ids, List<Integer> preferred) {}

    public OwnedMatches ownedMatches(String q) {
        CardQuery query = CardQuery.parse(q);
        Map<String, Object> params = new HashMap<>();
        String terms = termsSql(query, params);
        List<String> decks = query.requiredDecks();
        if (!decks.isEmpty()) params.put("deckShown", decks.getFirst());
        String preferred = decks.isEmpty() ? "0" : namedByDeck("p.printing_key");
        List<Integer> ids = new ArrayList<>();
        List<Integer> pref = new ArrayList<>();
        jdbc.sql("SELECT p.id_product, " + preferred + " AS preferred FROM card_search p"
                        + " LEFT JOIN current_price cp ON cp.id_product = p.id_product"
                        + " WHERE p.id_product IN (SELECT id_product FROM owned_item)" + terms)
                .params(params).query((rs, n) -> {
                    ids.add(rs.getInt(1));
                    if (rs.getBoolean(2)) pref.add(rs.getInt(1));
                    return null;
                }).list();
        return new OwnedMatches(ids, pref);
    }

    /**
     * The query tree as one "AND (...)", values bound as :t0, :t1, ... Type, rules text, mana value and colours come from
     * the printing's Scryfall card (alias sc), so products we couldn't link to Scryfall never match those terms.
     */
    static String termsSql(CardQuery query, Map<String, Object> params) {
        return query.isEmpty() ? "" : " AND " + nodeSql(query.root(), params, new int[1]);
    }

    /** {@code next} numbers the parameters :t0, :t1, ... across the whole tree. */
    private static String nodeSql(CardQuery.Node node, Map<String, Object> params, int[] next) {
        return switch (node) {
            case CardQuery.Term t -> {
                String cond = termSql(t, params, "t" + next[0]++);
                yield t.negated() ? not(cond) : "(" + cond + ")";
            }
            // NOT over a NULL (no Scryfall data, no price) would drop the row: a negation keeps cards it can't judge
            case CardQuery.Not n -> not(nodeSql(n.node(), params, next));
            case CardQuery.All a -> "(" + String.join(" AND ", a.nodes().stream().map(k -> nodeSql(k, params, next)).toList()) + ")";
            case CardQuery.Any a -> "(" + String.join(" OR ", a.nodes().stream().map(k -> nodeSql(k, params, next)).toList()) + ")";
        };
    }

    private static String not(String cond) {
        return "NOT COALESCE((" + cond + "), 0)";
    }

    private static String termSql(CardQuery.Term t, Map<String, Object> params, String name) {
        String p = ":" + name;
        params.put(name, t.value());
        return switch (t.field()) {
            // a crossover printing's other name too (flavor_name is NULL for nearly every row, so this is cheap)
            case NAME -> "(p.name LIKE '%' || " + p + " || '%' OR p.flavor_name LIKE '%' || " + p + " || '%')";
            case TYPE -> "p.type_line LIKE '%' || " + p + " || '%'";
            case TEXT -> "p.oracle_text LIKE '%' || " + p + " || '%'";
            case SET -> setSql(t, p);
            case RARITY -> "p.rarity = " + p;
            case OWNED -> (t.value().equals("y") ? "" : "NOT ")
                    + "EXISTS (SELECT 1 FROM owned_item oi WHERE oi.id_product = p.id_product)";
            // not correlated: the oracle ids of everything you own are read once per search (a few thousand), and
            // with the index on card_search(oracle_id) a required term looks the matching rows up instead of scanning
            case OWNED_CARD -> "p.oracle_id IN (SELECT pr.oracle_id FROM owned_item oi JOIN product pr ON pr.id_product = oi.id_product"
                    + " WHERE pr.oracle_id IS NOT NULL)";
            // the deck's cards (commander and main, not the maybeboard) by oracle id, read once: ~100 ids, so SQLite
            // starts from them through the oracle_id index rather than reading every row of card_search
            case DECK -> "p.oracle_id IN (SELECT sc.oracle_id FROM deck_card dc JOIN scryfall_card sc ON sc.id = dc.scryfall_id"
                    + " WHERE dc.board <> 'maybe' AND dc.deck_id IN " + deckIds(p) + ")";
            case COPIES -> compare("(SELECT COALESCE(SUM(oi.quantity), 0) FROM owned_item oi WHERE oi.id_product = p.id_product)",
                    t, p, params, 1);
            case COLOR -> colorSql("p.colors", t);
            case IDENTITY -> colorSql("p.color_identity", t);
            // prices are stored in cents, the query says euro
            case MANA_VALUE -> compare("p.cmc", t, p, params, 1);
            case PRICE -> compare("cp.price", t, p, params, 100);
            case YEAR -> compare("CAST(substr(p.released_at, 1, 4) AS INTEGER)", t, p, params, 1);
            // not correlated: SQLite reads the label's oracle ids once
            case FUNCTION -> "p.oracle_id IN (SELECT oracle_id FROM card_tag WHERE tag = " + p + ")";
            // the format is one of CardQuery.FORMATS (checked by the parser), so it can sit in the JSON path
            case LEGAL -> "json_extract(p.legalities, '$." + t.value() + "') IN ('legal', 'restricted')";
            case BANNED -> "json_extract(p.legalities, '$." + t.value() + "') = 'banned'";
            case RESTRICTED -> "json_extract(p.legalities, '$." + t.value() + "') = 'restricted'";
            case GAME_CHANGER -> "p.game_changer = 1";
        };
    }

    /**
     * A set's code means that set and no other, also where the code starts a word in another set's name (war, inv).
     * Its listings we couldn't link to a printing have the set's name but no code, so they're found by that name.
     * Not a code: with s= the whole name, with s: the start of a word in it. Never the middle of a word, or
     * "mps" would find Jumpstart.
     */
    private static String setSql(CardQuery.Term t, String p) {
        String ofCode = "(SELECT x.set_name FROM card_search x WHERE x.set_code = " + p + " COLLATE NOCASE)";
        String byCode = "p.set_code = " + p + " COLLATE NOCASE OR p.set_name IN " + ofCode;
        String byName = t.op() == CardQuery.Op.EQ ? "p.set_name = " + p + " COLLATE NOCASE"
                : "' ' || " + spaced("p.set_name") + " LIKE '% ' || " + spaced(p) + " || '%'";
        return "CASE WHEN EXISTS " + ofCode + " THEN " + byCode + " ELSE " + byName + " END";
    }

    /** With spaces for the signs a word can follow directly: "(other printing)", "Comic-Con", "URL/Convention". */
    private static String spaced(String text) {
        return "replace(replace(replace(" + text + ", '(', ' '), '-', ' '), '/', ' ')";
    }

    /** The deck a deck: value names: its name (any case) or its id. */
    private static String deckIds(String p) {
        return "(SELECT d.id FROM deck d WHERE d.name = " + p + " COLLATE NOCASE OR CAST(d.id AS TEXT) = " + p + ")";
    }

    /** Whether the printing is one of those in the deck bound as :deckShown. */
    private static String namedByDeck(String printingKey) {
        return printingKey + " IN (SELECT dc.scryfall_id FROM deck_card dc WHERE dc.deck_id IN " + deckIds(":deckShown") + ")";
    }

    /** A numeric term: {@code column op :tN}, or a range with :tN_lo / :tN_hi for the ends it has. */
    private static String compare(String column, CardQuery.Term t, String p, Map<String, Object> params, int scale) {
        String name = p.substring(1);
        params.remove(name);
        if (t.op() == CardQuery.Op.BETWEEN) {
            String[] ends = t.value().split("\\.\\.", -1);
            List<String> parts = new ArrayList<>();
            if (!ends[0].isEmpty()) {
                params.put(name + "_lo", Double.parseDouble(ends[0]) * scale);
                parts.add(column + " >= " + p + "_lo");
            }
            if (!ends[1].isEmpty()) {
                params.put(name + "_hi", Double.parseDouble(ends[1]) * scale);
                parts.add(column + " <= " + p + "_hi");
            }
            return String.join(" AND ", parts);
        }
        params.put(name, Double.parseDouble(t.value()) * scale);
        return column + " " + switch (t.op()) {
            case LT -> "<";
            case LE -> "<=";
            case GT -> ">";
            case GE -> ">=";
            case NE -> "<>";
            default -> "=";
        } + " " + p;
    }

    /**
     * {@code column} (p.colors or p.color_identity) holds WUBRG letters in that order ('' = colourless).
     * Letters are constants, so they're inlined.
     */
    private static String colorSql(String column, CardQuery.Term t) {
        String v = t.value();
        if (v.equals(CardQuery.MULTI)) return "length(" + column + ") >= 2";
        if (v.isEmpty() || t.op() == CardQuery.Op.EQ) return column + " = '" + v + "'";
        List<String> parts = new ArrayList<>();
        for (char c : CardQuery.WUBRG.toCharArray()) {
            boolean wanted = v.indexOf(c) >= 0;
            // GE: every wanted colour is there; LE: no colour outside the wanted ones
            if (t.op() == CardQuery.Op.GE && wanted) parts.add("instr(" + column + ", '" + c + "') > 0");
            if (t.op() == CardQuery.Op.LE && !wanted) parts.add("instr(" + column + ", '" + c + "') = 0");
        }
        if (t.op() == CardQuery.Op.LE) parts.add(column + " IS NOT NULL");
        return String.join(" AND ", parts);
    }

    /** Full Scryfall details for the card page. */
    public Optional<Map<String, Object>> scryfallDetails(String scryfallId) {
        if (scryfallId == null) return Optional.empty();
        return jdbc.sql("""
                SELECT mana_cost AS manaCost, type_line AS typeLine, oracle_text AS oracleText, flavor_text AS flavorText,
                       flavor_name AS flavorName, stats,
                       artist, image_large AS imageLarge, image_back AS imageBack, finishes, frame_effects AS frameEffects,
                       promo, full_art AS fullArt, scryfall_uri AS scryfallUri, cardmarket_uri AS cardmarketUri,
                       set_name AS setName, collector_number AS collectorNumber,
                       -- {"commander":"legal",...} for the formats search knows; 1 when Commander lists it as a game changer
                       legalities, COALESCE(game_changer, 0) AS gameChanger,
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
