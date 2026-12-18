package dk.renner.vault.catalog;

import dk.renner.vault.config.VaultProperties;
import dk.renner.vault.shared.AppState;
import dk.renner.vault.shared.Http;
import dk.renner.vault.shared.Inputs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.List;
import java.util.Optional;

/**
 * Keeps a local copy of Scryfall's "default cards" bulk file (every printing, with images and Cardmarket ids).
 * Scryfall publishes it daily; we refresh when ours is older than vault.scryfall-max-age-days.
 * Images are not downloaded: the UI loads them from Scryfall's image CDN, as Scryfall allows.
 */
@Service
public class ScryfallSync {
    private static final Logger log = LoggerFactory.getLogger(ScryfallSync.class);
    static final String STATE_KEY = "scryfall.syncedAt";
    /** Bump when ScryfallCardMapper stores more fields: existing data is then re-read from the downloaded file once. */
    static final String SCHEMA = "3";
    static final String SCHEMA_KEY = "scryfall.schema";
    /** Order-independent checksum of every stored field (not Scryfall's daily prices): LinkFingerprint reads it. */
    static final String CONTENT_KEY = "scryfall.contentHash";

    private final VaultProperties props;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AppState state;
    private final CardLinker linker;
    private final dk.renner.vault.shared.Activity activity;
    private final JsonMapper json = JsonMapper.builder().build();

    public ScryfallSync(VaultProperties props, JdbcTemplate jdbc, TransactionTemplate tx, AppState state, CardLinker linker,
                        dk.renner.vault.shared.Activity activity) {
        this.activity = activity;
        this.props = props;
        this.jdbc = jdbc;
        this.tx = tx;
        this.state = state;
        this.linker = linker;
    }

    public Optional<Instant> lastSync() {
        return state.get(STATE_KEY).map(Instant::parse);
    }

    public boolean isStale() {
        return needsReimport() && downloadedFile().isEmpty()
                || lastSync().map(t -> t.isBefore(Instant.now().minus(Duration.ofDays(props.scryfallMaxAgeDays()))))
                .orElse(true);
    }

    /** The bulk file we downloaded last, if it's still there. */
    public Optional<Path> downloadedFile() {
        Path file = props.downloadsDir().resolve("scryfall-default-cards.jsonl.gz");
        return java.nio.file.Files.exists(file) ? Optional.of(file) : Optional.empty();
    }

    /** Whether the stored cards were imported before the mapper stored everything it does now. */
    public boolean needsReimport() {
        Integer cards = jdbc.queryForObject("SELECT COUNT(*) FROM scryfall_card", Integer.class);
        return cards != null && cards > 0 && !state.get(SCHEMA_KEY).map(SCHEMA::equals).orElse(false);
    }

    /** Downloads the newest bulk file (≈55 MB) and returns where it was saved. */
    public Path download() throws IOException, InterruptedException {
        JsonNode index = json.readTree(Http.getString(props.scryfallBulkUrl()));
        String url = index.path("jsonl_download_uri").asString(null);
        if (url == null) url = index.path("download_uri").asString();
        Path target = props.downloadsDir().resolve("scryfall-default-cards.jsonl.gz");
        log.info("Downloading Scryfall bulk data from {}", url);
        Http.download(url, target);
        return target;
    }

    /** Imports a Scryfall bulk file (JSON Lines, optionally gzipped). */
    public synchronized int importFile(Path file) {
        try (var busy = activity.start("Importing Scryfall card data")) {
            return importNow(file);
        }
    }

    private int importNow(Path file) {
        Integer count = tx.execute(s -> {
            jdbc.update("DELETE FROM scryfall_card");
            int n = 0;
            var content = new ContentHash();
            List<Object[]> batch = new ArrayList<>(2_000);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(Inputs.open(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.strip();
                    if (line.isEmpty() || line.equals("[") || line.equals("]")) continue;
                    if (line.endsWith(",")) line = line.substring(0, line.length() - 1); // tolerate JSON array files
                    Object[] row = ScryfallCardMapper.toRow(json.readTree(line));
                    content.add(row);
                    batch.add(row);
                    n++;
                    if (batch.size() == 2_000) {
                        jdbc.batchUpdate(ScryfallCardMapper.INSERT_SQL, batch);
                        batch.clear();
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            jdbc.batchUpdate(ScryfallCardMapper.INSERT_SQL, batch);
            state.put(STATE_KEY, Instant.now().toString());
            state.put(SCHEMA_KEY, SCHEMA);
            state.put(CONTENT_KEY, content.value() + "/" + n);
            return n;
        });
        log.info("Imported {} Scryfall cards", count);
        linker.rebuildIfNeeded();  // most weekly downloads only bring a handful of new cards, or none
        return count == null ? 0 : count;
    }

    /** Sum of per-row hashes: the same cards in any order give the same value. */
    static final class ContentHash {
        private long sum;

        void add(Object[] row) {
            try {
                byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(java.util.Arrays.deepToString(row).getBytes(StandardCharsets.UTF_8));
                sum += java.nio.ByteBuffer.wrap(d).getLong();
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        String value() {
            return Long.toHexString(sum);
        }
    }
}
