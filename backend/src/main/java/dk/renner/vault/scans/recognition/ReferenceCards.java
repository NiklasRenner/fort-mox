package dk.renner.vault.scans.recognition;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** The Scryfall printings the scanner can recognise, read from {@code scryfall_card}. */
@Repository
public class ReferenceCards {
    private final JdbcClient jdbc;

    public ReferenceCards(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * What the scanner shows about a printing. {@code finishes} is Scryfall's list, e.g. "nonfoil,foil".
     * {@code back}: this is the printing's back face (a double-faced card), and {@code imageNormal} is that face's
     * picture (the JPEG, see ScryfallCardMapper); {@code id} is still the printing's. {@code flavorName}: the other name a crossover printing carries
     * (Scryfall's flavor_name), or null.
     */
    public record Card(String id, String oracleId, String name, String setCode, String setName, String collectorNumber,
                       String imageNormal, String finishes, boolean back, String flavorName) {
        public Card(String id, String oracleId, String name, String setCode, String setName, String collectorNumber,
                    String imageNormal, String finishes) {
            this(id, oracleId, name, setCode, setName, collectorNumber, imageNormal, finishes, false);
        }

        public Card(String id, String oracleId, String name, String setCode, String setName, String collectorNumber,
                    String imageNormal, String finishes, boolean back) {
            this(id, oracleId, name, setCode, setName, collectorNumber, imageNormal, finishes, back, null);
        }

        /** The card's id in the index: the printing id, or {@link #backKey} of it for a back face. */
        public String key() {
            return back ? backKey(id) : id;
        }
    }

    /**
     * The index id of a printing's back face: the printing id with its first dash turned into {@code ~} (the index
     * file holds ids of exactly 36 characters). Only double-faced printings have a back face picture of their own
     * (Scryfall's card_faces images, stored as image_back); the plain Magic card back is never indexed.
     */
    public static String backKey(String printingId) {
        return printingId.substring(0, 8) + BACK_MARK + printingId.substring(9);
    }

    static final char BACK_MARK = '~';

    static boolean isBack(String key) {
        return key.length() > 8 && key.charAt(8) == BACK_MARK;
    }

    /** Paper cards with a picture; tokens, emblems and art cards left out. */
    static final String SCANNABLE = """
            c.digital = 0 AND c.image_normal IS NOT NULL
            AND COALESCE(c.layout, '') NOT IN ('token', 'double_faced_token', 'emblem', 'art_series', 'vanguard')""";

    /** The cards for these index ids (printing ids, or {@link #backKey}s), keyed by index id. */
    public Map<String, Card> find(Collection<String> ids) {
        var out = new LinkedHashMap<String, Card>();
        if (ids.isEmpty()) return out;
        var printings = ids.stream().map(ReferenceCards::printingOf).distinct().toList();
        String marks = String.join(",", Collections.nCopies(printings.size(), "?"));
        record Row(String id, String oracleId, String name, String setCode, String setName, String collectorNumber,
                   String imageNormal, String imageBack, String finishes, String flavorName) {}
        var rows = new HashMap<String, Row>();
        jdbc.sql("""
                SELECT id, oracle_id, name, set_code, set_name, collector_number,
                       COALESCE(image_jpeg, image_normal) AS image_normal, COALESCE(image_back_jpeg, image_back) AS image_back, finishes,
                       flavor_name
                  FROM scryfall_card WHERE id IN (%s)""".formatted(marks))
                .params(printings).query(Row.class).list()
                .forEach(r -> rows.put(r.id(), r));
        for (String key : ids) {
            var r = rows.get(printingOf(key));
            if (r == null) continue;
            boolean back = isBack(key);
            if (back && r.imageBack() == null) continue;
            out.put(key, new Card(r.id(), r.oracleId(), r.name(), r.setCode(), r.setName(), r.collectorNumber(),
                    back ? r.imageBack() : r.imageNormal(), r.finishes(), back, r.flavorName()));
        }
        return out;
    }

    private static final Pattern STAMPED = Pattern.compile("(\\d+)[ps]"), SERIALISED = Pattern.compile("(\\d+)z");

    /**
     * The regular printing a stamped one is a copy of, or the card itself when it isn't one (or the regular isn't
     * known). Scryfall lists cards with a stamp as printings of their own: promo pack cards (planeswalker symbol) and
     * prerelease cards (date) as set "p" + the set's code, number + "p" or "s"; serialised cards in the same set,
     * number + "z". The picture and the small print are the regular card's; only the stamp differs.
     */
    public Card regular(Card card) {
        var serialised = SERIALISED.matcher(card.collectorNumber());
        if (serialised.matches()) return copy(card, card.setCode(), serialised.group(1));
        var stamped = STAMPED.matcher(card.collectorNumber());
        if (stamped.matches() && card.setCode().length() > 3 && card.setCode().startsWith("p"))
            return copy(card, card.setCode().substring(1), stamped.group(1));
        return card;
    }

    private Card copy(Card card, String setCode, String number) {
        return versions(card, setCode, List.of(number)).stream().findFirst().orElse(card);
    }

    /** The stamped copies of a regular printing (see {@link #regular}). */
    public List<Card> stamped(Card regular) {
        String n = regular.collectorNumber();
        var out = new ArrayList<>(versions(regular, "p" + regular.setCode(), List.of(n + "p", n + "s")));
        out.addAll(versions(regular, regular.setCode(), List.of(n + "z")));
        return out;
    }

    /** Printings of the same card (same face) with these numbers in a set. */
    private List<Card> versions(Card card, String setCode, List<String> numbers) {
        if (card.oracleId() == null) return List.of();
        var keys = jdbc.sql("""
                SELECT c.id FROM scryfall_card c
                 WHERE c.set_code = :set AND c.collector_number IN (:numbers) AND c.oracle_id = :oracle AND %s
                 ORDER BY c.collector_number""".formatted(SCANNABLE))
                .param("set", setCode).param("numbers", numbers).param("oracle", card.oracleId())
                .query(String.class).list().stream().map(id -> card.back() ? backKey(id) : id).toList();
        return List.copyOf(find(keys).values());
    }

    /** Every name a scannable card has ("A // B" for a double-faced one), crossover printings' other names included. */
    public List<String> names() {
        return jdbc.sql("""
                SELECT c.name FROM scryfall_card c WHERE %1$s
                UNION SELECT c.flavor_name FROM scryfall_card c WHERE c.flavor_name IS NOT NULL AND %1$s"""
                .formatted(SCANNABLE)).query(String.class).list();
    }

    /**
     * The printings with these names, at most {@code perName} of each (newest first), keyed by index id; a
     * double-faced printing comes with its back face too.
     */
    public Map<String, Card> byNames(Collection<String> names, int perName) {
        var keys = new ArrayList<String>();
        record Row(String id, boolean twoFaced) {}
        for (String name : names) {
            jdbc.sql("""
                    SELECT c.id, c.image_back IS NOT NULL AS two_faced FROM scryfall_card c
                     WHERE (c.name = ? OR c.flavor_name = ?) AND %s
                     ORDER BY c.released_at DESC, c.set_code, c.collector_number LIMIT ?"""
                    .formatted(SCANNABLE))
                    .params(name, name, perName).query(Row.class).list()
                    .forEach(r -> {
                        keys.add(r.id());
                        if (r.twoFaced()) keys.add(backKey(r.id()));
                    });
        }
        return find(keys);
    }

    static String printingOf(String key) {
        return isBack(key) ? key.substring(0, 8) + '-' + key.substring(9) : key;
    }

    public record Todo(String id, String imageNormal) {}

    /**
     * Every scannable printing, the ones you own or bought first (so your own cards are recognised early), then
     * newest sets first. The caller skips the ones already in the index.
     */
    public List<Todo> indexOrder() {
        // every front, and the back face of each double-faced printing right after its front
        return new ArrayList<>(jdbc.sql("""
                SELECT CASE WHEN f.face = 0 THEN f.id ELSE substr(f.id, 1, 8) || '%2$s' || substr(f.id, 10) END AS id,
                       f.image AS image_normal FROM (
                    SELECT c.id, 0 AS face, COALESCE(c.image_jpeg, c.image_normal) AS image, c.released_at, c.set_code, c.collector_number
                      FROM scryfall_card c WHERE %1$s
                    UNION ALL
                    SELECT c.id, 1, COALESCE(c.image_back_jpeg, c.image_back), c.released_at, c.set_code, c.collector_number
                      FROM scryfall_card c WHERE %1$s AND c.image_back IS NOT NULL
                ) f
                 ORDER BY f.id IN (SELECT COALESCE(p.printing_id, p.scryfall_id) FROM product p
                                    WHERE (p.id_product IN (SELECT id_product FROM collection_item)
                                           OR p.id_product IN (SELECT id_product FROM order_line))) DESC,
                          f.released_at DESC, f.set_code, f.collector_number, f.face""".formatted(SCANNABLE, BACK_MARK))
                .query(Todo.class).list());
    }

    /** Pictures to index: every scannable printing's front, plus the back face of the double-faced ones. */
    public int scannableCount() {
        return jdbc.sql("SELECT COUNT(*) + COUNT(c.image_back) FROM scryfall_card c WHERE " + SCANNABLE)
                .query(Integer.class).single();
    }
}
