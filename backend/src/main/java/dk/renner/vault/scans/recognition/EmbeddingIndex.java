package dk.renner.vault.scans.recognition;

import dk.renner.vault.config.VaultProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Fingerprints of Scryfall card images, one per printing, in {@code <data-dir>/scan-index/<model>.bin} and in memory.
 * The file is append-only (a 36-character Scryfall id plus 256 floats per record), so the background build can stop
 * at any moment and pick up where it was; a half-written last record is cut off on load. It's a cache: delete the
 * folder and it is built again. Searching is a plain dot product over every row (~100k rows, a few milliseconds).
 */
@Component
public class EmbeddingIndex {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingIndex.class);
    static final int ID_LEN = 36;
    static final int RECORD = ID_LEN + CardEmbedder.DIM * 4;

    private final Path file;
    private final List<String> ids = new ArrayList<>();
    private final Map<String, Integer> rows = new HashMap<>();
    private float[] vectors = new float[0];
    private boolean loaded;

    @Autowired
    public EmbeddingIndex(VaultProperties props) {
        this(props.dataDir().resolve("scan-index").resolve(ModelFiles.MODEL_VERSION + ".bin"));
    }

    EmbeddingIndex(Path file) {
        this.file = file;
    }

    public synchronized int size() {
        loadOnce();
        return ids.size();
    }

    public synchronized boolean contains(String id) {
        loadOnce();
        return rows.containsKey(id);
    }

    public synchronized Set<String> idSet() {
        loadOnce();
        return Set.copyOf(rows.keySet());
    }

    /** Adds fingerprints (unit length) for printings not in the index yet, on disk first. */
    public synchronized void add(List<String> newIds, float[][] newVectors) throws IOException {
        loadOnce();
        var buf = ByteBuffer.allocate(newIds.size() * RECORD).order(ByteOrder.LITTLE_ENDIAN);
        var keep = new ArrayList<Integer>();
        for (int i = 0; i < newIds.size(); i++) {
            String id = newIds.get(i);
            if (id.length() != ID_LEN || rows.containsKey(id)) continue;
            buf.put(id.getBytes(StandardCharsets.US_ASCII));
            for (float f : newVectors[i]) buf.putFloat(f);
            keep.add(i);
        }
        if (keep.isEmpty()) return;
        buf.flip();
        Files.createDirectories(file.getParent());
        try (var ch = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
            while (buf.hasRemaining()) ch.write(buf);
        }
        grow(ids.size() + keep.size());
        for (int i : keep) {
            System.arraycopy(newVectors[i], 0, vectors, ids.size() * CardEmbedder.DIM, CardEmbedder.DIM);
            rows.put(newIds.get(i), ids.size());
            ids.add(newIds.get(i));
        }
    }

    public record Hit(String printingId, float score) {}

    /** The {@code k} printings whose fingerprints point most nearly the same way as {@code q}, best first. */
    public synchronized List<Hit> nearest(float[] q, int k) {
        loadOnce();
        int n = ids.size();
        if (n == 0) return List.of();
        int kk = Math.min(k, n);
        // brute force over ~100k rows: split across the cores, then merge each part's best
        int parts = Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), n / 5000));
        int per = (n + parts - 1) / parts;
        return IntStream.range(0, parts).parallel()
                .mapToObj(p -> top(q, kk, p * per, Math.min(n, (p + 1) * per)))
                .flatMap(List::stream)
                .sorted(Comparator.comparingDouble(Hit::score).reversed())
                .limit(kk)
                .toList();
    }

    private List<Hit> top(float[] q, int k, int from, int to) {
        int[] best = new int[k];
        float[] score = new float[k];
        Arrays.fill(score, Float.NEGATIVE_INFINITY);
        for (int r = from; r < to; r++) {
            float s = 0;
            int o = r * CardEmbedder.DIM;
            for (int d = 0; d < CardEmbedder.DIM; d++) s += vectors[o + d] * q[d];
            if (s <= score[k - 1]) continue;
            int j = k - 1;
            while (j > 0 && score[j - 1] < s) {
                score[j] = score[j - 1];
                best[j] = best[j - 1];
                j--;
            }
            score[j] = s;
            best[j] = r;
        }
        var out = new ArrayList<Hit>(k);
        for (int j = 0; j < k && score[j] != Float.NEGATIVE_INFINITY; j++) out.add(new Hit(ids.get(best[j]), score[j]));
        return out;
    }

    private void grow(int rowsNeeded) {
        int need = rowsNeeded * CardEmbedder.DIM;
        if (need > vectors.length) vectors = Arrays.copyOf(vectors, Math.max(need, vectors.length * 3 / 2));
    }

    private void loadOnce() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(file)) return;
        try (var ch = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            long whole = ch.size() / RECORD;
            if (ch.size() % RECORD != 0) {
                log.info("Card index: dropping a half-written last record");
                ch.truncate(whole * RECORD);
            }
            grow((int) whole);
            var buf = ByteBuffer.allocate(RECORD * 1024).order(ByteOrder.LITTLE_ENDIAN);
            byte[] id = new byte[ID_LEN];
            ch.position(0);
            while (ch.read(buf) > 0 || buf.position() > 0) {
                buf.flip();
                while (buf.remaining() >= RECORD) {
                    buf.get(id);
                    String s = new String(id, StandardCharsets.US_ASCII);
                    int row = ids.size();
                    for (int d = 0; d < CardEmbedder.DIM; d++) vectors[row * CardEmbedder.DIM + d] = buf.getFloat();
                    if (rows.putIfAbsent(s, row) == null) ids.add(s);
                }
                buf.compact();
                if (buf.position() > 0 && ch.position() >= ch.size()) break;
            }
            log.info("Card index: {} printings loaded", ids.size());
        } catch (IOException e) {
            log.warn("Card index unreadable, starting over: {}", e.toString());
            ids.clear();
            rows.clear();
        }
    }
}
