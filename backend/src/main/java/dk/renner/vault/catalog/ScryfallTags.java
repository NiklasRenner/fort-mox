package dk.renner.vault.catalog;

import dk.renner.vault.config.VaultProperties;
import dk.renner.vault.shared.Activity;
import dk.renner.vault.shared.AppState;
import dk.renner.vault.shared.Hashing;
import dk.renner.vault.shared.Http;
import dk.renner.vault.shared.Inputs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * What cards do (removal, ramp, card draw ...), for the search box's {@code otag:} filter and the card page.
 * The labels and the Scryfall Tagger tags behind them are listed in {@code card-tags.txt}. Scryfall publishes every
 * oracle tag daily as a bulk file on data.scryfall.io (no rate limit there), so a refresh is one small API request for
 * the file's address plus one download (~6 MB). A tag counts with all its child tags (removal includes
 * removal-creature ...), as Scryfall's own otag: search does. Names in card-tags.txt are matched against each tag's
 * slug, label and aliases, because Scryfall says slugs may change. Refreshed as often as the card data, and when
 * card-tags.txt changes. All or nothing: if the download fails, the tags from last time stay.
 */
@Service
public class ScryfallTags {
    private static final Logger log = LoggerFactory.getLogger(ScryfallTags.class);
    static final String SYNCED_KEY = "scryfall.tags.syncedAt";
    static final String LIST_KEY = "scryfall.tags.list";
    private static final String BULK_INDEX = "https://api.scryfall.com/bulk-data/oracle-tags";

    /** One label and the Scryfall tags that give it. */
    public record Label(String name, List<String> tags) {}

    /** One tag from the bulk file: the cards tagged with it directly, and its child tags' ids. */
    record Tag(String id, Set<String> names, Set<String> oracleIds, List<String> childIds) {}

    private final VaultProperties props;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AppState state;
    private final Activity activity;
    private final List<Label> labels;
    private final JsonMapper json = JsonMapper.builder().build();

    public ScryfallTags(VaultProperties props, JdbcTemplate jdbc, TransactionTemplate tx, AppState state, Activity activity) {
        this.props = props;
        this.jdbc = jdbc;
        this.tx = tx;
        this.state = state;
        this.activity = activity;
        this.labels = readLabels();
    }

    /** Never downloaded, older than the card data's max age, or card-tags.txt changed since. */
    public boolean isStale() {
        if (!state.get(LIST_KEY).map(listHash()::equals).orElse(false)) return true;
        return state.get(SYNCED_KEY).map(Instant::parse)
                .map(t -> t.isBefore(Instant.now().minus(Duration.ofDays(props.scryfallMaxAgeDays()))))
                .orElse(true);
    }

    public synchronized void refresh() throws IOException, InterruptedException {
        try (var busy = activity.start("Downloading card tags from Scryfall")) {
            String url = text(json.readTree(Http.getString(BULK_INDEX)).path("jsonl_download_uri"));
            if (url == null) throw new IOException("Scryfall's bulk-data index has no oracle tags file");
            Path file = props.downloadsDir().resolve("scryfall-oracle-tags.jsonl.gz");
            Http.download(url, file);
            Map<String, Set<String>> byLabel;
            try (var in = new BufferedReader(new InputStreamReader(Inputs.open(file), StandardCharsets.UTF_8))) {
                byLabel = resolve(readTags(in.lines()));
            }
            int rows = store(byLabel);
            log.info("Stored {} card tags ({} labels) from {}", rows, labels.size(), url);
        }
    }

    /** The bulk file's lines (one tag object each) as tags; art tags are skipped. */
    List<Tag> readTags(Stream<String> lines) {
        List<Tag> out = new ArrayList<>();
        lines.map(String::strip).filter(l -> !l.isEmpty()).forEach(line -> {
            JsonNode t = json.readTree(line);
            if (!"oracle".equals(text(t.path("type")))) return;
            Set<String> names = new LinkedHashSet<>();
            names.add(norm(text(t.path("slug"))));
            names.add(norm(text(t.path("label"))));
            t.path("aliases").forEach(a -> names.add(norm(a.asString())));
            names.remove(null);
            Set<String> ids = new LinkedHashSet<>();
            t.path("taggings").forEach(g -> {
                String id = text(g.path("oracle_id"));
                if (id != null) ids.add(id);
            });
            List<String> children = new ArrayList<>();
            t.path("child_ids").forEach(c -> children.add(c.asString()));
            out.add(new Tag(text(t.path("id")), names, ids, children));
        });
        return out;
    }

    /** Each label's cards: every card tagged with one of its tags or their descendants. */
    Map<String, Set<String>> resolve(List<Tag> tags) {
        Map<String, Tag> byId = new HashMap<>();
        Map<String, Tag> byName = new HashMap<>();
        for (Tag t : tags) {
            byId.put(t.id(), t);
            // a slug wins over another tag's alias with the same text
            t.names().forEach(n -> byName.putIfAbsent(n, t));
        }
        for (Tag t : tags) byName.put(t.names().iterator().next(), t); // its slug comes first
        Map<String, Set<String>> out = new LinkedHashMap<>();
        for (Label label : labels) {
            Set<String> ids = new LinkedHashSet<>();
            for (String name : label.tags()) {
                Tag tag = byName.get(norm(name));
                if (tag == null) {
                    log.warn("card-tags.txt: Scryfall has no oracle tag \"{}\" (label {})", name, label.name());
                    continue;
                }
                collect(tag, byId, ids, new HashSet<>());
            }
            out.put(label.name(), ids);
        }
        return out;
    }

    private static void collect(Tag tag, Map<String, Tag> byId, Set<String> into, Set<String> seen) {
        if (!seen.add(tag.id())) return;  // the hierarchy should be a tree, but don't trust it
        into.addAll(tag.oracleIds());
        for (String c : tag.childIds()) {
            Tag child = byId.get(c);
            if (child != null) collect(child, byId, into, seen);
        }
    }

    private static String norm(String s) {
        return s == null || s.isBlank() ? null : s.strip().toLowerCase(Locale.ROOT).replaceAll("[\\s_]+", "-");
    }

    /** Replaces every stored tag in one transaction. */
    public int store(Map<String, Set<String>> byLabel) {
        Integer n = tx.execute(s -> {
            jdbc.update("DELETE FROM card_tag");
            List<Object[]> rows = new ArrayList<>();
            byLabel.forEach((label, ids) -> ids.forEach(id -> rows.add(new Object[]{label, id})));
            jdbc.batchUpdate("INSERT OR IGNORE INTO card_tag (tag, oracle_id) VALUES (?, ?)", rows);
            state.put(SYNCED_KEY, Instant.now().toString());
            state.put(LIST_KEY, listHash());
            return rows.size();
        });
        return n == null ? 0 : n;
    }

    /** The labels a card has, in the order of card-tags.txt. */
    public List<String> tagsOf(String oracleId) {
        if (oracleId == null) return List.of();
        Set<String> has = new HashSet<>(
                jdbc.queryForList("SELECT tag FROM card_tag WHERE oracle_id = ?", String.class, oracleId));
        return labels.stream().map(Label::name).filter(has::contains).toList();
    }

    /** Every label with how many cards have it, in the order of card-tags.txt. */
    public List<Map<String, Object>> counts() {
        Map<String, Integer> n = new LinkedHashMap<>();
        jdbc.query("SELECT tag, COUNT(*) AS n FROM card_tag GROUP BY tag", rs -> {
            n.put(rs.getString("tag"), rs.getInt("n"));
        });
        return labels.stream().map(l -> Map.<String, Object>of("name", l.name(), "cards", n.getOrDefault(l.name(), 0))).toList();
    }

    public Optional<Instant> lastSync() {
        return state.get(SYNCED_KEY).map(Instant::parse);
    }

    private static String text(JsonNode v) {
        return v.isMissingNode() || v.isNull() ? null : v.asString();
    }

    /** Reads "label = tag tag ..." lines; # starts a comment. */
    static List<Label> parseLabels(String text) {
        List<Label> out = new ArrayList<>();
        for (String raw : text.split("\n")) {
            String line = raw.replaceAll("#.*", "").strip();
            if (line.isEmpty()) continue;
            String[] parts = line.split("=", 2);
            if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                throw new IllegalStateException("card-tags.txt: expected \"label = tag ...\", got \"" + raw + "\"");
            }
            out.add(new Label(parts[0].strip().toLowerCase(), List.of(parts[1].strip().toLowerCase().split("\\s+"))));
        }
        return List.copyOf(out);
    }

    private static List<Label> readLabels() {
        try (var in = new ClassPathResource("card-tags.txt").getInputStream()) {
            return parseLabels(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String listHash() {
        return Hashing.sha256(labels.toString()).substring(0, 16);
    }
}
