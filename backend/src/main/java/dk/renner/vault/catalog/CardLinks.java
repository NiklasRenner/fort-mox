package dk.renner.vault.catalog;

import dk.renner.vault.ingest.IngestJobs;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Looking at and correcting how Cardmarket products are tied to Scryfall printings (see {@link CardLinker}):
 * totals per link method, expansions and their anchor sets, and your own overrides (table link_override).
 */
@Service
public class CardLinks {
    private final JdbcClient jdbc;
    private final CardLinker linker;
    private final IngestJobs ingest;
    private final CatalogRepository catalog;

    public CardLinks(JdbcClient jdbc, CardLinker linker, IngestJobs ingest, CatalogRepository catalog) {
        this.jdbc = jdbc;
        this.linker = linker;
        this.ingest = ingest;
        this.catalog = catalog;
    }

    public record MethodCount(LinkMethod method, boolean certain, int products, int owned) {
        public MethodCount(LinkMethod method, int products, int owned) {
            this(method, method.certain, products, owned);
        }
    }

    /** How many products (and of those, how many you own) were linked each way. */
    public List<MethodCount> methodCounts() {
        return jdbc.sql("""
                SELECT link_method AS method, COUNT(*) AS products,
                       SUM(id_product IN (SELECT id_product FROM owned_item)) AS owned
                FROM product WHERE is_mtg = 1 AND hidden = 0 GROUP BY link_method""")
                .query((rs, n) -> new MethodCount(LinkMethod.valueOf(rs.getString("method")), rs.getInt("products"), rs.getInt("owned")))
                .list().stream().sorted(Comparator.comparing(MethodCount::method)).toList();
    }

    public record Expansion(int idExpansion, String name, String anchorSetCode, String anchorSetName, String anchorMethod,
                            Double coverage, int products, int exact, int manual, int sameNumber, int sameSet, int twinSet, int nameOnly,
                            int none, int owned, int ownedUncertain) {}

    /** Every Cardmarket expansion with its anchor and link counts; ones with your uncertain cards first. */
    public List<Expansion> expansions() {
        return jdbc.sql("""
                SELECT e.id_expansion, e.name, e.anchor_set_code, e.anchor_set_name, e.anchor_method, e.coverage, e.products,
                       SUM(p.link_method = 'CARDMARKET_ID') AS exact,
                       SUM(p.link_method = 'MANUAL') AS manual, SUM(p.link_method IN ('SAME_NUMBER', 'FREED_PRINTING', 'OTHER_LISTING', 'SPECIAL_FOIL', 'WITHDRAWN')) AS same_number, SUM(p.link_method = 'SAME_SET') AS same_set,
                       SUM(p.link_method = 'TWIN_SET') AS twin_set, SUM(p.link_method = 'NAME_ONLY') AS name_only,
                       SUM(p.link_method = 'NONE') AS none,
                       SUM(o.id_product IS NOT NULL) AS owned,
                       SUM(o.id_product IS NOT NULL AND NOT p.link_certain) AS owned_uncertain
                FROM cm_expansion e
                JOIN product p ON p.id_expansion = e.id_expansion AND p.is_mtg = 1 AND p.hidden = 0
                LEFT JOIN (SELECT DISTINCT id_product FROM owned_item) o ON o.id_product = p.id_product
                GROUP BY e.id_expansion
                ORDER BY owned_uncertain DESC, (COUNT(*) - SUM(p.link_certain)) DESC""").query(Expansion.class).list();
    }

    /** Products of one expansion, or (expansion null) your owned cards that aren't linked exactly. */
    public List<CardSummary> products(Integer idExpansion, boolean onlyUncertain) {
        String where = idExpansion != null
                ? "id_expansion = :exp AND is_mtg = 1 AND hidden = 0"
                : "id_product IN (SELECT id_product FROM owned_item) AND hidden = 0";
        if (onlyUncertain || idExpansion == null) where += " AND NOT link_certain";
        List<Integer> ids = jdbc.sql("SELECT id_product FROM product WHERE " + where + " ORDER BY name LIMIT 1000")
                .param("exp", idExpansion == null ? -1 : idExpansion).query(Integer.class).list();
        return catalog.summaries(ids).stream().sorted(Comparator.comparing(CardSummary::name)).toList();
    }

    public record Candidate(String id, String name, String setName, String setCode, String collectorNumber,
                            String releasedAt, String imageNormal, boolean promo, String borderColor, Integer cardmarketId) {}

    /** Scryfall printings you could pin a product to: same front-face name (tokens by their base name). */
    public List<Candidate> candidates(int idProduct) {
        String name = jdbc.sql("SELECT COALESCE(cp.name, p.name) FROM product p LEFT JOIN cm_product cp ON cp.id_product = p.id_product WHERE p.id_product = ?")
                .param(idProduct).query(String.class).optional().orElseThrow(() -> new IllegalArgumentException("No such card"));
        String match = CardNames.cardmarketMatchName(name);
        return jdbc.sql("""
                SELECT id, name, set_name, set_code, collector_number, released_at, image_normal, promo, border_color, cardmarket_id
                FROM scryfall_card
                WHERE match_name = :n AND kind <> 'ART_SERIES'
                ORDER BY released_at, set_code, CAST(collector_number AS INTEGER), collector_number
                LIMIT 300""").param("n", match).query(Candidate.class).list();
    }

    /** Pins a product to a Scryfall printing (or, with null, removes your pin) and re-links. */
    public void override(int idProduct, String scryfallId, String note) {
        ingest.exclusive(() -> {
            if (scryfallId == null) {
                jdbc.sql("DELETE FROM link_override WHERE id_product = ?").param(idProduct).update();
            } else {
                if (jdbc.sql("SELECT COUNT(*) FROM scryfall_card WHERE id = ?").param(scryfallId).query(Integer.class).single() == 0)
                    throw new IllegalArgumentException("Unknown Scryfall card");
                jdbc.sql("""
                        INSERT INTO link_override (id_product, scryfall_id, note, created_at) VALUES (?, ?, ?, ?)
                        ON CONFLICT(id_product) DO UPDATE SET scryfall_id = excluded.scryfall_id, note = excluded.note,
                            created_at = excluded.created_at""")
                        .params(idProduct, scryfallId, note == null || note.isBlank() ? null : note.trim(), Instant.now().toString())
                        .update();
            }
            linker.rebuild();
            return null;
        });
    }

    public Map<String, Object> overview() {
        return Map.of("methods", methodCounts(), "expansions", expansions());
    }
}
