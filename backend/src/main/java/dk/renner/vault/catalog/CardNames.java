package dk.renner.vault.catalog;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How card names are compared and classified, in one place. Pure: see CardNamesTest.
 * CardLinker stores the results (scryfall_card.match_name / kind, product.match_name / version / kind / token)
 * so its SQL compares plain columns.
 *
 * <ul>
 *   <li>Scryfall: "Fire // Ice" is matched by its front face, "fire".</li>
 *   <li>Cardmarket: "Swamp (V.2)" is version 2 of "swamp"; "Angel Token (White 4/4)" is the token "angel".</li>
 * </ul>
 */
public final class CardNames {
    private CardNames() {}

    /** What kind of thing a product or printing is. Everything but CARD is hidden unless you own or bought it. */
    public enum Kind { CARD, TOKEN, NON_CARD, ART_SERIES }

    private static final Pattern VERSION = Pattern.compile("^(.*?) \\(V\\.(\\d+)\\).*$");

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    private static String frontFace(String name) {
        int i = name.indexOf(" // ");
        return i >= 0 ? name.substring(0, i) : name;
    }

    /** Scryfall's name as we compare it: the front face, lower case. */
    public static String scryfallMatchName(String name) {
        return name == null ? null : lower(frontFace(name));
    }

    /** Scryfall's layout and type line: tokens and emblems are matched apart from cards. */
    public static Kind scryfallKind(String typeLine, String layout) {
        if ("art_series".equals(layout)) return Kind.ART_SERIES;
        boolean token = typeLine != null && lower(typeLine).startsWith("token");
        if (token || "token".equals(layout) || "double_faced_token".equals(layout) || "emblem".equals(layout)) return Kind.TOKEN;
        return Kind.CARD;
    }

    /** Cardmarket's name without " (V.2)", lower case. */
    public static String cardmarketBase(String name) {
        Matcher m = VERSION.matcher(name);
        return lower((m.matches() ? m.group(1) : name).trim());
    }

    /** Cardmarket's "(V.n)": which of several printings of the name in a set, in collector number order. */
    public static Integer version(String name) {
        Matcher m = VERSION.matcher(name);
        return m.matches() ? Integer.valueOf(m.group(2)) : null;
    }

    /** Whether Cardmarket names it as a token ("Angel Token (White 4/4)"): compared with Scryfall's tokens. */
    public static boolean isToken(String name) {
        String base = cardmarketBase(name);
        return base.endsWith(" token") || base.contains(" token (") || base.contains(" token //");
    }

    /** Cardmarket's name as we compare it with {@link #scryfallMatchName}: base name, token name, or front face. */
    public static String cardmarketMatchName(String name) {
        String base = cardmarketBase(name);
        if (isToken(name)) return base.substring(0, base.indexOf(" token"));
        return frontFace(base);
    }

    private static final List<String> NON_CARDS =
            List.of("online code", "arena code", "filler card", "summary card", "puzzle card");

    /** Tokens, emblems, counters, codes and filler by their Cardmarket (or Scryfall) name. */
    public static Kind nameKind(String name) {
        String n = lower(name);
        if (n.startsWith("art series:")) return Kind.ART_SERIES;
        if (n.startsWith("bounty:") || NON_CARDS.stream().anyMatch(n::contains)) return Kind.NON_CARD;
        if (n.endsWith(" token") || n.contains(" token (") || n.contains(" token //") || n.contains(" token) //")
                || n.endsWith(" emblem") || n.contains(" emblem (") || n.startsWith("emblem ") || n.endsWith(" counter")) {
            return Kind.TOKEN;
        }
        return Kind.CARD;
    }
}
