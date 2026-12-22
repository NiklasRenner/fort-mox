package dk.renner.vault.scans.recognition;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds which card names a line of read text could be. The reader often drops spaces ("RunAwayTogether"), misreads
 * a letter ("Scaiding Tarn") or loses the end or start of a long name ("Scalding Tar", "Legion's Emperor"), so names
 * are compared with only letters and digits kept, by edit distance, and a long enough piece of a name also counts.
 * Only gives candidates: the picture check still has to agree before anything is called a match.
 */
public final class CardNameMatch {
    /** lines shorter than this (letters and digits) are skipped: too many names contain them */
    static final int MIN_LEN = 5;
    /** how alike a line and a name must be (1 - edits / longer length) */
    static final double ALIKE = 0.8;
    /** a piece of a name counts when it is at least this long and this share of the name */
    static final int PIECE_LEN = 8;
    static final double PIECE_SHARE = 0.6;

    public record Hit(String name, double score) {}

    private final Map<String, List<String>> byKey = new HashMap<>();
    private final List<String> keys;

    /** {@code names}: card names; a double-faced card's "A // B" counts as A and as B too. */
    public CardNameMatch(Collection<String> names) {
        for (String n : names) {
            add(n, n);
            if (n.contains(" // ")) for (String face : n.split(" // ")) add(face, n);
        }
        keys = List.copyOf(byKey.keySet());
    }

    private void add(String text, String name) {
        String k = key(text);
        if (k.length() < 2) return;
        var list = byKey.computeIfAbsent(k, x -> new ArrayList<>());
        if (!list.contains(name)) list.add(name);
    }

    static String key(String s) {
        var sb = new StringBuilder();
        for (char c : Normalizer.normalize(s, Normalizer.Form.NFD).toLowerCase().toCharArray())
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) sb.append(c);
        return sb.toString();
    }

    /** The names this line could be, best first (at most {@code limit}). */
    public List<Hit> match(String line, int limit) {
        String q = key(line);
        if (q.length() < MIN_LEN) return List.of();
        var best = new LinkedHashMap<String, Double>();
        var exact = byKey.get(q);
        if (exact != null) exact.forEach(n -> best.put(n, 1.0));
        else {
            for (String k : keys) {
                double score = 0;
                int longer = Math.max(k.length(), q.length());
                int edits = maxEdits(longer);
                if (Math.abs(k.length() - q.length()) <= edits) {
                    int d = distance(q, k, edits + 1);
                    if (d <= edits) score = 1 - (double) d / longer;
                }
                if (score == 0 && q.length() >= PIECE_LEN && q.length() >= k.length() * PIECE_SHARE && k.contains(q))
                    score = ALIKE * q.length() / k.length() + (1 - ALIKE) * PIECE_SHARE;
                if (score > 0) for (String n : byKey.get(k)) best.merge(n, score, Math::max);
            }
        }
        return best.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(limit).map(e -> new Hit(e.getKey(), e.getValue())).toList();
    }

    /** the most edits a name of this length may be off by */
    static int maxEdits(int length) {
        return (int) Math.floor(length * (1 - ALIKE) + 1e-9);
    }

    /** Levenshtein distance, giving up (returning {@code cap}) once it can't be below {@code cap}. */
    static int distance(String a, String b, int cap) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
                rowMin = Math.min(rowMin, cur[j]);
            }
            if (rowMin >= cap) return cap;
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return Math.min(prev[b.length()], cap);
    }

    /** Names for several lines together: each name once, with its best score, best first. */
    public List<Hit> matchAll(Collection<String> lines, int perLine, int limit) {
        var best = new LinkedHashMap<String, Double>();
        for (String l : lines) for (var h : match(l, perLine)) best.merge(h.name(), h.score(), Math::max);
        return best.entrySet().stream().sorted(Map.Entry.<String, Double>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey(Comparator.naturalOrder())))
                .limit(limit).map(e -> new Hit(e.getKey(), e.getValue())).toList();
    }
}
