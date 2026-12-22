package dk.renner.vault.decks;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.*;

/**
 * What decks read from the card data: Scryfall printings (by id, by set + collector number, by name), the Cardmarket
 * listing that prices a printing in a finish, and how many copies of a card the collection has. Read only.
 */
@Repository
public class Printings {
    private final JdbcClient jdbc;

    public Printings(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One Scryfall printing with what the deck page shows and checks. {@code colorIdentity} is WUBRG letters. */
    public record Printing(String id, String oracleId, String name, String setCode, String setName,
                           String collectorNumber, String releasedAt, String manaCost, String typeLine, String oracleText,
                           Double cmc, String colorIdentity, String finishes, String imageNormal, String imageArtCrop,
                           String imageBack, String artist, String legalities, boolean gameChanger) {

        public List<String> finishList() {
            return finishes == null ? List.of() : List.of(finishes.split(","));
        }

        /** Legendary creatures, and cards whose text says so (some planeswalkers, backgrounds aside). */
        public boolean canBeCommander() {
            String t = typeLine == null ? "" : typeLine.split(" // ")[0];
            return (t.contains("Legendary") && t.contains("Creature"))
                    || (oracleText != null && oracleText.contains("can be your commander"));
        }

        /** Basic lands and cards like Relentless Rats may be in a deck any number of times. */
        public boolean anyNumber() {
            return (typeLine != null && typeLine.startsWith("Basic"))
                    || (oracleText != null && oracleText.contains("A deck can have any number of cards named"));
        }
    }

    private static final String SELECT = """
            SELECT id, oracle_id, name, set_code, set_name, collector_number, released_at, mana_cost, type_line,
                   oracle_text, cmc, color_identity, finishes, image_normal, image_art_crop, image_back, artist, legalities,
                   COALESCE(game_changer, 0) AS game_changer
            FROM scryfall_card sc""";

    /** Real cards only: no Art Series, tokens or emblems. */
    private static final String PLAYABLE = " COALESCE(sc.layout, '') NOT IN ('art_series', 'token', 'double_faced_token', 'emblem')";

    public Map<String, Printing> byIds(Collection<String> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<String, Printing> out = new HashMap<>();
        for (Printing p : jdbc.sql(SELECT + " WHERE id IN (:ids)").param("ids", ids).query(Printing.class).list()) {
            out.put(p.id(), p);
        }
        return out;
    }

    public Optional<Printing> bySetAndNumber(String setCode, String collectorNumber) {
        // Scryfall's set codes are lower case; an exact match uses idx_scry_set_number
        return jdbc.sql(SELECT + " WHERE set_code = ? AND collector_number = ? AND" + PLAYABLE + " LIMIT 1")
                .params(setCode.toLowerCase(Locale.ROOT), collectorNumber).query(Printing.class).optional();
    }

    /**
     * The printing to use for a card named without (a known) printing: in {@code setCode} if given and it has one;
     * else one you own, else the newest paper, non-promo one. The name may be a double-faced card's front face alone.
     */
    public Optional<Printing> byName(String name, String setCode) {
        String order = """
                 ORDER BY (:set <> '' AND set_code = :set COLLATE NOCASE) DESC, COALESCE(digital, 0),
                   EXISTS (SELECT 1 FROM owned_item o JOIN product p ON p.id_product = o.id_product
                           WHERE p.printing_id = sc.id OR (p.printing_id IS NULL AND p.scryfall_id = sc.id)) DESC,
                   promo, image_normal IS NULL, released_at DESC, id
                 LIMIT 1""";
        String set = setCode == null ? "" : setCode;
        Optional<Printing> exact = jdbc.sql(SELECT + " WHERE name = :name COLLATE NOCASE AND" + PLAYABLE + order)
                .param("name", name).param("set", set).query(Printing.class).optional();
        if (exact.isPresent() || name.contains(" // ")) return exact;
        return jdbc.sql(SELECT + " WHERE name LIKE :front AND" + PLAYABLE + order)
                .param("front", name + " // %").param("set", set)
                .query(Printing.class).optional();
    }

    /** Every printing of a card (same oracle id), newest first, for "change printing". */
    public List<Printing> printingsOf(String oracleId) {
        return jdbc.sql(SELECT + " WHERE oracle_id = ? AND COALESCE(digital, 0) = 0 AND" + PLAYABLE
                        + " ORDER BY released_at DESC, set_code, length(collector_number), collector_number")
                .param(oracleId).query(Printing.class).list();
    }

    public record Key(String printingId, String finish) {}

    /**
     * The Cardmarket listing that sells each printing in each finish, for its price. In this order: a listing of only
     * that finish (Cardmarket sometimes lists a finish on its own); a listing that is this printing before one that only
     * borrows its art (Great Furnace: The List MRD-282 is listing 695310, while 687572 is the foil-only Secret Lair copy
     * that borrows its art); one with a price in that finish; a plain foil before a special one; shown before hidden.
     * Scans going into the collection (scans.ScanImport) use the same choice.
     */
    public Map<Key, Integer> listings(Collection<Key> keys) {
        if (keys.isEmpty()) return Map.of();
        Set<String> ids = new HashSet<>();
        keys.forEach(k -> ids.add(k.printingId()));
        record Listing(int idProduct, String printing, boolean exact, String finish, boolean special, boolean hidden,
                       boolean pricedNonfoil, boolean pricedFoil) {
            boolean priced(String f) {
                return "nonfoil".equals(f) ? pricedNonfoil : pricedFoil;
            }
        }
        List<Listing> rows = jdbc.sql("""
                SELECT p.id_product, COALESCE(p.printing_id, p.scryfall_id) AS printing, p.printing_id IS NOT NULL AS exact,
                       p.finish, p.foil_treatment IS NOT NULL AS special, p.hidden,
                       COALESCE(e.has_nonfoil, 0) AS priced_nonfoil, COALESCE(e.has_foil, 0) AS priced_foil
                FROM product p LEFT JOIN price_evidence e ON e.id_product = p.id_product
                WHERE p.is_mtg = 1 AND (p.printing_id IN (:ids) OR (p.printing_id IS NULL AND p.scryfall_id IN (:ids)))""")
                .param("ids", ids).query(Listing.class).list();
        Map<Key, Integer> out = new HashMap<>();
        for (Key k : keys) {
            Comparator<Listing> best = Comparator.comparing((Listing l) -> l.finish() == null)
                    .thenComparing(l -> !l.exact()).thenComparing(l -> !l.priced(k.finish()))
                    .thenComparing(Listing::special).thenComparing(Listing::hidden).thenComparingInt(Listing::idProduct);
            rows.stream()
                    .filter(l -> l.printing().equals(k.printingId()) && (l.finish() == null || l.finish().equals(k.finish())))
                    .min(best).ifPresent(l -> out.put(k, l.idProduct()));
        }
        return out;
    }

    /** Copies in the collection per card: of each printing, and of the card in any printing. */
    public record Owned(Map<String, Integer> byPrinting, Map<String, Integer> byOracle) {
        public int printing(String id) {
            return byPrinting.getOrDefault(id, 0);
        }

        public int card(String oracleId) {
            return oracleId == null ? 0 : byOracle.getOrDefault(oracleId, 0);
        }
    }

    public Owned owned(Collection<String> oracleIds) {
        Map<String, Integer> byPrinting = new HashMap<>(), byOracle = new HashMap<>();
        if (oracleIds.isEmpty()) return new Owned(byPrinting, byOracle);
        record Row(String oracleId, String printing, int quantity) {}
        jdbc.sql("""
                SELECT p.oracle_id, COALESCE(p.printing_id, p.scryfall_id) AS printing, SUM(o.quantity) AS quantity
                FROM owned_item o JOIN product p ON p.id_product = o.id_product
                WHERE p.oracle_id IN (:oracles)
                GROUP BY 1, 2""").param("oracles", oracleIds).query(Row.class).list().forEach(r -> {
            if (r.printing() != null) byPrinting.merge(r.printing(), r.quantity(), Integer::sum);
            byOracle.merge(r.oracleId(), r.quantity(), Integer::sum);
        });
        return new Owned(byPrinting, byOracle);
    }

    /** The Scryfall printing a Cardmarket listing is (or borrows the art of), and the finish it sells if split. */
    public record ListingPrinting(String printingId, String finish) {}

    public Optional<ListingPrinting> printingOfListing(int idProduct) {
        return jdbc.sql("SELECT COALESCE(printing_id, scryfall_id) AS printing_id, finish FROM product WHERE id_product = ?")
                .param(idProduct).query(ListingPrinting.class).optional().filter(l -> l.printingId() != null);
    }
}
