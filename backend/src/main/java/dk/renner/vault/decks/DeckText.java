package dk.renner.vault.decks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deck lists as text, the way Moxfield (and Arena / MTGO / most deck sites) export them, and back. Pure, no database.
 * <pre>
 * 1 Caesar, Legion's Emperor (PIP) 529 *F*
 * 3 Mountain (PIP) 323
 * 1 Dollmaker's Shop / Porcelain Gallery (DSK) 4
 *
 * SIDEBOARD:
 * 1 Grave Pact (CMD) 85
 * </pre>
 * Set and collector number are optional ({@code 1 Sol Ring}, {@code 1x Sol Ring}, {@code Sol Ring}); {@code *F*} is foil,
 * {@code *E*} etched; Moxfield's {@code #tags} and other {@code *X*} markers are ignored. Section headings
 * (Commander, Deck, Sideboard, Maybeboard, with or without a colon or {@code //}) set the board of the lines after them.
 * Moxfield's plain export has no commander heading: it lists the commander first, which {@link DeckImporter} works out.
 */
public final class DeckText {
    private DeckText() {}

    public enum Board {
        COMMANDER, MAIN, MAYBE;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Board of(String key) {
            return valueOf(key.toUpperCase(Locale.ROOT));
        }
    }

    /**
     * One card line. {@code board} is null when no heading came before it (main, or the commander: see
     * DeckImporter). {@code finish} is nonfoil, foil or etched.
     */
    public record Line(int lineNo, String raw, Board board, int quantity, String name, String setCode,
                       String collectorNumber, String finish) {}

    /** A line that isn't a card line or a heading. */
    public record Problem(int lineNo, String raw, String message) {}

    public record Parsed(List<Line> lines, List<Problem> problems, boolean hasCommanderHeading) {}

    private static final Pattern CARD = Pattern.compile(
            "^(?:(\\d+)\\s*[xX]?\\s+)?(.+?)(?:\\s+\\(([A-Za-z0-9]{2,8})\\)(?:\\s+([^\\s*]+))?)?((?:\\s+\\*[A-Za-z]+\\*)*)$");
    private static final Pattern HEADING = Pattern.compile("^(?://\\s*)?([A-Za-z ]+?)\\s*:?\\s*(?:\\(\\d+\\))?$");

    public static Parsed parse(String text) {
        List<Line> lines = new ArrayList<>();
        List<Problem> problems = new ArrayList<>();
        Board board = null;
        boolean commanderHeading = false;
        boolean about = false; // inside Arena's "About" block ("Name My Deck")
        String[] rows = text == null ? new String[0] : text.split("\\R");
        for (int i = 0; i < rows.length; i++) {
            String raw = rows[i];
            String s = raw.strip();
            if (s.isEmpty()) continue;
            Matcher h = HEADING.matcher(s);
            if (h.matches()) {
                Board b = heading(h.group(1));
                if (b != null) {
                    board = b;
                    about = false;
                    commanderHeading |= b == Board.COMMANDER;
                    continue;
                }
                if (isIgnoredHeading(h.group(1))) {
                    about = h.group(1).strip().equalsIgnoreCase("about");
                    continue;
                }
            }
            if (s.startsWith("//") || s.startsWith("#")) continue; // comments
            if (about && s.regionMatches(true, 0, "Name ", 0, 5)) continue;
            s = s.replaceAll("\\s+#\\S.*$", ""); // Moxfield tags: "1 Sol Ring (CMM) 703 #Ramp #!Staple"
            Matcher m = CARD.matcher(s);
            if (!m.matches()) {
                problems.add(new Problem(i + 1, raw, "Couldn't read this line"));
                continue;
            }
            int qty = m.group(1) == null ? 1 : Integer.parseInt(m.group(1));
            if (qty <= 0) {
                problems.add(new Problem(i + 1, raw, "Quantity must be at least 1"));
                continue;
            }
            String markers = m.group(5).toUpperCase(Locale.ROOT);
            String finish = markers.contains("*E*") ? "etched" : markers.contains("*F*") ? "foil" : "nonfoil";
            lines.add(new Line(i + 1, raw, board, qty, normaliseName(m.group(2)),
                    m.group(3) == null ? null : m.group(3).toLowerCase(Locale.ROOT), m.group(4), finish));
        }
        return new Parsed(lines, problems, commanderHeading);
    }

    private static Board heading(String word) {
        return switch (word.strip().toLowerCase(Locale.ROOT)) {
            case "commander", "commanders" -> Board.COMMANDER;
            case "deck", "main", "mainboard", "main deck", "companion" -> Board.MAIN;
            case "sideboard", "side", "maybeboard", "maybe", "considering" -> Board.MAYBE;
            default -> null;
        };
    }

    private static boolean isIgnoredHeading(String word) {
        return switch (word.strip().toLowerCase(Locale.ROOT)) {
            case "about", "tokens", "attractions", "stickers", "planes", "schemes" -> true;
            default -> false;
        };
    }

    /** "Dollmaker's Shop / Porcelain Gallery" (Moxfield) and "A // B" (Scryfall) are the same card. */
    static String normaliseName(String name) {
        return name.strip().replaceAll("\\s+/{1,2}\\s+", " // ").replace('’', '\'');
    }

    /** One card for {@link #format}. */
    public record Entry(Board board, int quantity, String name, String setCode, String collectorNumber, String finish) {}

    /**
     * Moxfield's text format: commanders first, then the deck by name, then the maybeboard under "SIDEBOARD:"
     * (where Moxfield puts it when you paste it back). Double-faced names use Moxfield's single slash.
     */
    public static String format(List<Entry> cards) {
        StringBuilder sb = new StringBuilder();
        List<Entry> sorted = cards.stream()
                .sorted(Comparator.comparing((Entry e) -> e.board().ordinal())
                        .thenComparing(e -> e.name().toLowerCase(Locale.ROOT)))
                .toList();
        boolean maybeStarted = false;
        for (Entry e : sorted) {
            if (e.board() == Board.MAYBE && !maybeStarted) {
                if (!sb.isEmpty()) sb.append('\n');
                sb.append("SIDEBOARD:\n");
                maybeStarted = true;
            }
            sb.append(e.quantity()).append(' ').append(e.name().replace(" // ", " / "));
            if (e.setCode() != null) {
                sb.append(" (").append(e.setCode().toUpperCase(Locale.ROOT)).append(')');
                if (e.collectorNumber() != null) sb.append(' ').append(e.collectorNumber());
            }
            if ("foil".equals(e.finish())) sb.append(" *F*");
            else if ("etched".equals(e.finish())) sb.append(" *E*");
            sb.append('\n');
        }
        return sb.toString();
    }
}
