package dk.renner.vault.orders;

import dk.renner.vault.shared.Money;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses one article of the "Description" column. Formats seen in real exports:
 * <pre>
 * 1x Banon, the Returners' Leader (Commander: FINAL FANTASY) - 78 - Rare - NM - English - 0,49 EUR
 * 1x Narwhal (Homelands) - Rare - NM - English - 0,95 EUR                     (no collector number)
 * 1x Swamp (V.1) (Universes Beyond: Fallout) - 321 - Land - NM - English - Foil - 0,45 EUR
 * 2x 100 KMC Perfect Sized Sleeves (Version 2) - English - 2,89 EUR          (not a single)
 * </pre>
 * The condition token (NM, EX, ...) anchors the parse: everything before it is name/number/rarity,
 * everything after is language, modifiers and price.
 */
public final class ArticleDescriptionParser {
    private ArticleDescriptionParser() {}

    static final Set<String> CONDITIONS = Set.of("MT", "NM", "EX", "GD", "LP", "PL", "PO");
    private static final Pattern HEAD = Pattern.compile("^(\\d+)x\\s+(.*?)\\s*\\(([^()]*)\\)\\s*$");
    private static final Pattern HEAD_NO_SET = Pattern.compile("^(\\d+)x\\s+(.*)$");

    public static ParsedLine parse(int lineNo, int idProduct, String description, String localizedName) {
        String raw = description.trim();
        List<String> parts = Arrays.stream(raw.split(" - ")).map(String::trim).toList();
        if (parts.size() < 2) throw new IllegalArgumentException("Unrecognised article: " + raw);

        long price = Money.parseCents(parts.getLast());

        int conditionIdx = -1;
        for (int i = 1; i < parts.size() - 1; i++) {
            if (CONDITIONS.contains(parts.get(i))) {
                conditionIdx = i;
            }
        }

        // Head: "<qty>x <name> (<expansion>)" — may be several parts if the name itself contained " - ".
        int headEnd; // exclusive
        String rarity = null, number = null, condition = null, language;
        boolean foil = false, signed = false, altered = false;
        ParsedLine.Kind kind;

        if (conditionIdx > 0) {
            kind = ParsedLine.Kind.SINGLE;
            condition = parts.get(conditionIdx);
            rarity = parts.get(conditionIdx - 1);
            int rarityIdx = conditionIdx - 1;
            if (rarityIdx >= 2) {
                number = parts.get(rarityIdx - 1);
                headEnd = rarityIdx - 1;
            } else {
                headEnd = rarityIdx;
            }
            language = conditionIdx + 1 < parts.size() - 1 ? parts.get(conditionIdx + 1) : null;
            for (int i = conditionIdx + 2; i < parts.size() - 1; i++) {
                switch (parts.get(i)) {
                    case "Foil" -> foil = true;
                    case "Signed" -> signed = true;
                    case "Altered" -> altered = true;
                    default -> { /* unknown modifier (e.g. "First Edition"): kept in raw description */ }
                }
            }
        } else {
            kind = ParsedLine.Kind.OTHER;
            headEnd = Math.max(1, parts.size() - 2);
            language = parts.size() >= 3 ? parts.get(parts.size() - 2) : null;
        }

        String head = String.join(" - ", parts.subList(0, headEnd));
        int quantity;
        String name, expansion = null;
        Matcher m = HEAD.matcher(head);
        if (m.matches()) {
            quantity = Integer.parseInt(m.group(1));
            name = m.group(2).trim();
            expansion = m.group(3).trim();
        } else {
            Matcher m2 = HEAD_NO_SET.matcher(head);
            if (!m2.matches()) throw new IllegalArgumentException("Unrecognised article: " + raw);
            quantity = Integer.parseInt(m2.group(1));
            name = m2.group(2).trim();
        }
        if (localizedName != null && !localizedName.isBlank()) name = localizedName.trim();

        return new ParsedLine(lineNo, idProduct, quantity, name, expansion, number, rarity, condition, language,
                foil, signed, altered, price, kind, raw);
    }
}
