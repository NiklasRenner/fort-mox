package dk.renner.vault.scans.recognition;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The Scryfall printings the scanner can recognise, read from {@code scryfall_card}. */
@Repository
public class ReferenceCards {
    private final JdbcClient jdbc;

    public ReferenceCards(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** What the scanner shows about a printing. {@code finishes} is Scryfall's list, e.g. "nonfoil,foil". */
    public record Card(String id, String oracleId, String name, String setCode, String setName, String collectorNumber,
                       String imageNormal, String finishes) {}

    /** Paper cards with a picture; tokens, emblems and art cards left out. */
    static final String SCANNABLE = """
            c.digital = 0 AND c.image_normal IS NOT NULL
            AND COALESCE(c.layout, '') NOT IN ('token', 'double_faced_token', 'emblem', 'art_series', 'vanguard')""";

    public Map<String, Card> find(Collection<String> ids) {
        var out = new LinkedHashMap<String, Card>();
        if (ids.isEmpty()) return out;
        var list = List.copyOf(ids);
        String marks = String.join(",", java.util.Collections.nCopies(list.size(), "?"));
        jdbc.sql("""
                SELECT id, oracle_id, name, set_code, set_name, collector_number, image_normal, finishes
                  FROM scryfall_card WHERE id IN (%s)""".formatted(marks))
                .params(list).query(Card.class).list()
                .forEach(c -> out.put(c.id(), c));
        return out;
    }

    public record Todo(String id, String imageNormal) {}

    /**
     * Every scannable printing, the ones you own or bought first (so your own cards are recognised early), then
     * newest sets first. The caller skips the ones already in the index.
     */
    public List<Todo> indexOrder() {
        return new ArrayList<>(jdbc.sql("""
                SELECT c.id, c.image_normal
                  FROM scryfall_card c
                 WHERE %s
                 ORDER BY c.id IN (SELECT COALESCE(p.printing_id, p.scryfall_id) FROM product p
                                    WHERE (p.id_product IN (SELECT id_product FROM collection_item)
                                           OR p.id_product IN (SELECT id_product FROM order_line))) DESC,
                          c.released_at DESC, c.set_code, c.collector_number""".formatted(SCANNABLE))
                .query(Todo.class).list());
    }

    public int scannableCount() {
        return jdbc.sql("SELECT COUNT(*) FROM scryfall_card c WHERE " + SCANNABLE).query(Integer.class).single();
    }
}
