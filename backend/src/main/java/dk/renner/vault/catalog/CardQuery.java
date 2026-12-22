package dk.renner.vault.catalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The search box's small query language, a subset of Scryfall's:
 * <pre>
 *   bolt                 name contains "bolt" (several words: each must appear)
 *   "lightning bolt"     name contains the phrase
 *   n:bolt               name, same as a bare word
 *   t:goblin             type line contains (t:"legendary creature" for a phrase)
 *   o:"draw a card"      rules text contains (also oracle: and d:)
 *   s:mh3   s:horizons   a set's code finds that set only; anything else finds the sets with a word in their name
 *                        starting so (s:kaladesh: Kaladesh, Kaladesh Inventions, ...; s:"modern hor" for a phrase)
 *   s=kaladesh           exactly the set with that name (or code)
 *   r:mythic  r:m        rarity (c, u, r, m, s, b or the full word)
 *   mv:3  mv:2-4  mv:-2  mana value: exact, a range, or a range open at one end (mv:5- is 5 or more); also m: and cmc:
 *   mv&lt;=2  mv!=1        = &lt; &lt;= &gt; &gt;= != work too (also for p:, y: and own:)
 *   p:1-10  p:-1  p:50-  price in euro (the card's value), always a range
 *   y:2020  y:2010-2015  release year, or a range of years (y:-2002, y:2020-)
 *   is:owned  !is:owned  this listing is in your collection or not (the old o:y / o:n / o:a still read that way)
 *   is:ownedcard         you own the card in some printing, not necessarily this one (!is:ownedcard: in none)
 *   deck:kefka  deck:4   in that deck (its name, any case, or its id), commander or main board; the deck's own
 *                        printing is the one shown
 *   own:2  own&gt;=1       copies of this listing you own (own:0 = none)
 *   otag:removal         what the card does, a label from card-tags.txt (Scryfall Tagger); also tag: and function:
 *   f:modern  l:edh      legal in a format (vintage counts restricted cards); also legal: and format:;
 *                        banned:legacy, restricted:vintage; f:duel (or f:dc) is Duel Commander, and restricted:duel
 *                        its cards banned as commander only
 *   is:gamechanger  is:gc  on the Commander Game Changers list
 *   c:rg                 colours include red and green (c:c colourless, c:m multicoloured)
 *   c=rg  c&lt;=rg         exactly red and green / only red, green or both (or colourless)
 *   i:wub                Commander colour identity within white, blue, black (colourless cards too);
 *                        i=wub exactly, i&gt;=wub at least; also id: and identity:
 *   !t:creature          a leading ! negates any term
 *   t:goblin or t:elf    either ("|" works too); terms side by side must all match, as with "and" or "&amp;"
 *   c:r (t:goblin | t:dragon)    parentheses group; !( ... ) negates a group
 * </pre>
 * "and" binds tighter than "or", as in Scryfall. Search runs as you type, so half-typed queries are read kindly:
 * a missing ")" is closed, a stray ")" or a trailing "or" / "and" is ignored.
 * Parsing is pure (no SQL) so it is easy to test; {@link CatalogRepository} turns the tree into SQL.
 */
public record CardQuery(Node root) {

    /** The query as a tree: terms combined with {@link All} (and), {@link Any} (or) and {@link Not}. */
    public sealed interface Node permits Term, All, Any, Not {}

    public record All(List<Node> nodes) implements Node {}

    public record Any(List<Node> nodes) implements Node {}

    public record Not(Node node) implements Node {}

    public enum Field {
        NAME, TYPE, TEXT, SET, RARITY, MANA_VALUE, COLOR, IDENTITY, PRICE, YEAR, OWNED, OWNED_CARD, COPIES, DECK, FUNCTION,
        LEGAL, BANNED, RESTRICTED, GAME_CHANGER
    }

    /** BETWEEN's value is "low..high" with either end possibly empty (open). */
    public enum Op {
        CONTAINS, EQ, NE, LT, LE, GT, GE, BETWEEN;

        /** Typed as ":" or "=". */
        boolean isPlain() {
            return this == CONTAINS || this == EQ;
        }
    }

    /**
     * One condition. {@code value} is lower case text, a number (mana value, price in euro, year), "low..high" for
     * BETWEEN, canonical WUBRG letters (colour), or y/n (owned). Keys follow Scryfall where both have the same idea.
     */
    public record Term(Field field, Op op, String value, boolean negated) implements Node {}

    private static final Map<String, Field> KEYS = Map.ofEntries(
            Map.entry("n", Field.NAME), Map.entry("t", Field.TYPE),
            Map.entry("o", Field.TEXT), Map.entry("oracle", Field.TEXT), Map.entry("d", Field.TEXT),
            Map.entry("s", Field.SET), Map.entry("r", Field.RARITY),
            Map.entry("mv", Field.MANA_VALUE), Map.entry("m", Field.MANA_VALUE), Map.entry("cmc", Field.MANA_VALUE),
            Map.entry("c", Field.COLOR),
            Map.entry("i", Field.IDENTITY), Map.entry("id", Field.IDENTITY), Map.entry("identity", Field.IDENTITY),
            Map.entry("p", Field.PRICE), Map.entry("y", Field.YEAR),
            Map.entry("own", Field.COPIES), Map.entry("owned", Field.COPIES),
            Map.entry("otag", Field.FUNCTION), Map.entry("tag", Field.FUNCTION), Map.entry("function", Field.FUNCTION),
            Map.entry("f", Field.LEGAL), Map.entry("format", Field.LEGAL),
            Map.entry("l", Field.LEGAL), Map.entry("legal", Field.LEGAL), Map.entry("banned", Field.BANNED),
            Map.entry("restricted", Field.RESTRICTED), Map.entry("deck", Field.DECK));

    /** The formats legal:/banned:/restricted: know; ScryfallCardMapper stores legality for these only. */
    public static final List<String> FORMATS = List.of("standard", "pioneer", "modern", "legacy", "vintage", "commander", "duel", "pauper");

    /** Duel Commander, Scryfall's key. Its "restricted" cards are the ones banned as commander but fine in the deck. */
    public static final String DUEL_COMMANDER = "duel";

    /** The formats with a commander: 100 cards, one of each, within the commander's colours. */
    public static final Set<String> COMMANDER_FORMATS = Set.of("commander", DUEL_COMMANDER);

    private static final Map<String, String> FORMAT_ALIASES = Map.of("edh", "commander", "std", "standard",
            "dc", DUEL_COMMANDER, "duelcommander", DUEL_COMMANDER, "duel commander", DUEL_COMMANDER);

    /** A format as typed ("EDH", "dc") as its key; not necessarily one of {@link #FORMATS}. */
    public static String formatKey(String typed) {
        String f = typed.strip().toLowerCase(Locale.ROOT);
        return FORMAT_ALIASES.getOrDefault(f, f);
    }

    private static final Pattern RANGE = Pattern.compile("(\\d+(?:[.,]\\d+)?)?-(\\d+(?:[.,]\\d+)?)?");

    private static final Map<String, String> RARITIES = Map.of(
            "c", "common", "u", "uncommon", "r", "rare", "m", "mythic", "s", "special", "b", "bonus");

    private static final Map<String, String> COLOR_WORDS = Map.of(
            "white", "W", "blue", "U", "black", "B", "red", "R", "green", "G");

    static final String WUBRG = "WUBRG";
    /** Colour value meaning "two or more colours". */
    static final String MULTI = "M";

    // "(" (maybe negated), ")", "&", "|", or a term: optional "!", optional key + operator, then a quoted phrase or a
    // run of characters that aren't spaces, quotes, parentheses, & or |
    private static final Pattern TOKEN = Pattern.compile(
            "(?<open>!?\\()|(?<close>\\))|(?<and>&)|(?<or>\\|)"
            + "|(?<neg>!?)(?:(?<key>[A-Za-z]+)(?<op><=|>=|!=|:|=|<|>))?(?<val>\"[^\"]*\"?|[^\\s()\"&|]+)");

    /** The token for "or" between the terms and parentheses that {@link Parser} reads. */
    private static final Object OR = new Object();

    public static CardQuery parse(String input) {
        List<Object> tokens = new ArrayList<>();
        Matcher m = TOKEN.matcher(input == null ? "" : input);
        while (m.find()) {
            if (m.group("open") != null) tokens.add(m.group("open"));
            else if (m.group("close") != null) tokens.add(")");
            else if (m.group("or") != null || isWord(m, "or")) tokens.add(OR);
            else if (m.group("and") != null || isWord(m, "and")) continue;  // side by side already means and
            else {
                Term t = term(m);
                if (t != null) tokens.add(t);
            }
        }
        var parser = new Parser(tokens);
        Node root = parser.or();
        while (parser.pos < tokens.size()) {  // a stray ")": skip it and read on
            parser.pos++;
            root = new All(List.of(root, parser.or()));
        }
        return new CardQuery(simplify(root));
    }

    /** The unquoted, un-negated bare word {@code word} (any case), i.e. an operator. */
    private static boolean isWord(Matcher m, String word) {
        return m.group("val") != null && m.group("neg").isEmpty() && m.group("key") == null
                && m.group("val").equalsIgnoreCase(word);
    }

    /** Recursive descent: or := and ("or" and)* ; and := unit* ; unit := term | "(" or ")" | "!(" or ")". */
    private static final class Parser {
        final List<Object> tokens;
        int pos;

        Parser(List<Object> tokens) {
            this.tokens = tokens;
        }

        Node or() {
            List<Node> any = new ArrayList<>(List.of(and()));
            while (pos < tokens.size() && tokens.get(pos) == OR) {
                pos++;
                any.add(and());  // a trailing "or" adds an empty group, dropped by simplify
            }
            return new Any(any);
        }

        Node and() {
            List<Node> all = new ArrayList<>();
            while (pos < tokens.size() && tokens.get(pos) != OR && !")".equals(tokens.get(pos))) {
                Object t = tokens.get(pos++);
                if (t instanceof Term term) {
                    all.add(term);
                } else {
                    Node group = or();
                    if (pos < tokens.size()) pos++;  // the ")"; a missing one is closed at the end
                    all.add("!(".equals(t) ? new Not(group) : group);
                }
            }
            return new All(all);
        }
    }

    /** Drops empty groups and unwraps groups of one, so "bolt" is just the term. Empty groups match everything. */
    private static Node simplify(Node n) {
        return switch (n) {
            case Term t -> t;
            case Not not -> {
                Node inner = simplify(not.node());
                yield inner instanceof All a && a.nodes().isEmpty() ? inner : new Not(inner);
            }
            case All a -> {
                List<Node> kids = new ArrayList<>();
                for (Node k : a.nodes()) {
                    Node s = simplify(k);
                    if (s instanceof All inner) kids.addAll(inner.nodes()); else kids.add(s);
                }
                yield kids.size() == 1 ? kids.getFirst() : new All(kids);
            }
            case Any a -> {
                List<Node> kids = new ArrayList<>();
                for (Node k : a.nodes()) {
                    Node s = simplify(k);
                    if (s instanceof All inner && inner.nodes().isEmpty()) continue;  // "x or" while typing
                    if (s instanceof Any nested) kids.addAll(nested.nodes()); else kids.add(s);
                }
                yield kids.size() == 1 ? kids.getFirst() : kids.isEmpty() ? new All(List.of()) : new Any(kids);
            }
        };
    }

    /** Every term in the tree, in the order typed. */
    public List<Term> terms() {
        List<Term> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    /** Whether any term, negated or not, is about this. */
    boolean uses(Field field) {
        return terms().stream().anyMatch(t -> t.field() == field);
    }

    private static void collect(Node n, List<Term> out) {
        switch (n) {
            case Term t -> out.add(t);
            case Not not -> collect(not.node(), out);
            case All a -> a.nodes().forEach(k -> collect(k, out));
            case Any a -> a.nodes().forEach(k -> collect(k, out));
        }
    }

    /** One term, or null when the token says nothing (a lone "!", empty quotes, o:a). */
    private static Term term(Matcher m) {
        boolean negated = !m.group("neg").isEmpty();
        String key = m.group("key");
        String raw = m.group("val");
        String value = unquote(raw);
        String opText = m.group("op");
        if (key == null) {
            if (value.isBlank() || value.equals("!")) return null; // empty quotes, a lone "!"
            return new Term(Field.NAME, Op.CONTAINS, value.toLowerCase(Locale.ROOT), negated);
        }
        String k = key.toLowerCase(Locale.ROOT);
        if (value.isBlank()) throw new IllegalArgumentException("\"" + key + opText + "\" needs a value");
        Op op = op(opText);
        if (k.equals("is")) return is(key, opText, op, value, negated);
        Field field = KEYS.get(k);
        if (field == null) {
            throw new IllegalArgumentException("Unknown filter \"" + key + opText
                    + "\". Use n: t: o: s: r: mv: c: i: p: y: own: otag: f: banned: restricted: deck: or is:");
        }
        // o:y / o:n / o:a meant owned before o: became rules text (as on Scryfall); old links keep working
        if (field == Field.TEXT && k.equals("o") && op.isPlain() && !raw.startsWith("\"")) {
            String v = value.toLowerCase(Locale.ROOT);
            if (v.equals("y")) return new Term(Field.OWNED, Op.EQ, "y", negated);
            if (v.equals("n")) return new Term(Field.OWNED, Op.EQ, "n", negated);
            if (v.equals("a")) return null;
        }
        return switch (field) {
            case SET -> {
                if (!op.isPlain()) throw badOp(key, opText);
                yield new Term(field, op, value.toLowerCase(Locale.ROOT).strip(), negated);
            }
            case NAME, TYPE, TEXT -> {
                if (!op.isPlain()) throw badOp(key, opText);
                yield new Term(field, Op.CONTAINS, value.toLowerCase(Locale.ROOT), negated);
            }
            case RARITY -> {
                if (!op.isPlain()) throw badOp(key, opText);
                yield new Term(field, Op.EQ, rarity(value), negated);
            }
            case MANA_VALUE, PRICE, YEAR, COPIES -> numeric(field, key, op, value, negated);
            case LEGAL, BANNED, RESTRICTED -> {
                if (!op.isPlain()) throw badOp(key, opText);
                String f = formatKey(value);
                if (!FORMATS.contains(f)) throw new IllegalArgumentException("Unknown format \"" + value + "\". Use "
                        + String.join(", ", FORMATS) + (k.equals("f") ? ". For what a card does, use otag:" + value : ""));
                yield new Term(field, Op.EQ, f, negated);
            }
            case DECK -> {
                if (!op.isPlain()) throw badOp(key, opText);
                yield new Term(field, Op.EQ, value.toLowerCase(Locale.ROOT).strip(), negated);
            }
            case GAME_CHANGER, OWNED, OWNED_CARD -> throw new IllegalStateException("only through is:");
            case FUNCTION -> {
                if (!op.isPlain()) throw badOp(key, opText);
                // otag:"card advantage" and otag:card_advantage mean otag:card-advantage
                yield new Term(field, Op.EQ, value.toLowerCase(Locale.ROOT).strip().replaceAll("[\\s_]+", "-"), negated);
            }
            case COLOR -> {
                String colors = colors(value);
                if (op == Op.NE || op == Op.LT || op == Op.GT || colors.equals(MULTI) && op != Op.CONTAINS) {
                    throw badOp(key, opText);
                }
                // c: means "includes", like Scryfall
                yield new Term(field, op == Op.CONTAINS ? Op.GE : op, colors, negated);
            }
            case IDENTITY -> {
                String colors = colors(value);
                if (op == Op.NE || op == Op.LT || op == Op.GT || colors.equals(MULTI)) throw badOp(key, opText);
                // i: means "fits in this deck": the card's identity is within these colours (Commander's rule)
                yield new Term(field, op == Op.CONTAINS ? Op.LE : op, colors, negated);
            }
        };
    }

    /** is:owned (in your collection) and is:gamechanger / is:gc. */
    private static Term is(String key, String opText, Op op, String value, boolean negated) {
        if (!op.isPlain()) throw badOp(key, opText);
        String v = value.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        return switch (v) {
            case "owned", "own", "collection" -> new Term(Field.OWNED, Op.EQ, "y", negated);
            case "ownedcard", "owncard" -> new Term(Field.OWNED_CARD, Op.EQ, "y", negated);
            case "gamechanger", "gc" -> new Term(Field.GAME_CHANGER, Op.EQ, "y", negated);
            default -> throw new IllegalArgumentException(
                    "is: knows is:owned, is:ownedcard and is:gamechanger (or is:gc), not \"is:" + value + "\"");
        };
    }

    /** The decks named by deck: terms that must match (not under a negation or an or), in the order typed. */
    public List<String> requiredDecks() {
        return required(Field.DECK);
    }

    /** The name words that must match, joined ("lightning bolt"), for best-match ordering; "" without any. */
    public String requiredName() {
        return String.join(" ", required(Field.NAME));
    }

    private List<String> required(Field field) {
        List<Term> positive = new ArrayList<>();
        collectRequired(root, positive);
        return positive.stream().filter(t -> t.field() == field).map(Term::value).toList();
    }

    private static void collectRequired(Node n, List<Term> out) {
        switch (n) {
            case Term t -> { if (!t.negated()) out.add(t); }
            case All a -> a.nodes().forEach(k -> collectRequired(k, out));
            case Any a -> { if (a.nodes().size() == 1) collectRequired(a.nodes().getFirst(), out); }
            case Not not -> { }
        }
    }

    public boolean isEmpty() {
        return root instanceof All a && a.nodes().isEmpty();
    }

    private static String unquote(String raw) {
        if (!raw.startsWith("\"")) return raw;
        String inner = raw.substring(1);
        return inner.endsWith("\"") ? inner.substring(0, inner.length() - 1) : inner;  // tolerate a missing end quote
    }

    private static Op op(String s) {
        return switch (s) {
            case ":" -> Op.CONTAINS;
            case "=" -> Op.EQ;
            case "!=" -> Op.NE;
            case "<" -> Op.LT;
            case "<=" -> Op.LE;
            case ">" -> Op.GT;
            default -> Op.GE;
        };
    }

    private static IllegalArgumentException badOp(String key, String op) {
        return new IllegalArgumentException("\"" + key + op + "\" isn't supported. Use " + key + ":");
    }

    private static String rarity(String v) {
        String s = v.toLowerCase(Locale.ROOT);
        if (RARITIES.containsKey(s)) return RARITIES.get(s);
        if (RARITIES.containsValue(s)) return s;
        throw new IllegalArgumentException("Unknown rarity \"" + v + "\". Use common, uncommon, rare, mythic, special or bonus");
    }

    /**
     * m:, p: and y:. With ":" or "=" the value may be a range "a-b" with either end left out. A single number is an
     * exact match for m: and the whole year for y:; a price is always a range.
     */
    private static Term numeric(Field field, String key, Op op, String value, boolean negated) {
        Matcher range = RANGE.matcher(value);
        if (op.isPlain() && range.matches()) {
            if (range.group(1) == null && range.group(2) == null) throw new IllegalArgumentException(
                    "A range needs at least one end, like " + key + ":1-5, " + key + ":-5 or " + key + ":5-");
            String low = range.group(1) == null ? "" : number(field, range.group(1));
            String high = range.group(2) == null ? "" : number(field, range.group(2));
            return new Term(field, Op.BETWEEN, low + ".." + high, negated);
        }
        if (field == Field.PRICE && op.isPlain()) throw new IllegalArgumentException(
                "Price is a range in euro, like p:1-10, p:-1 (up to 1) or p:50- (50 and up)");
        String n = number(field, value);
        if (field == Field.YEAR && op.isPlain()) return new Term(field, Op.BETWEEN, n + ".." + n, negated);
        return new Term(field, op == Op.CONTAINS ? Op.EQ : op, n, negated);
    }

    private static String number(Field field, String v) {
        try {
            double d = Double.parseDouble(v.replace(',', '.'));
            if (d < 0 || Double.isNaN(d) || Double.isInfinite(d)) throw new NumberFormatException();
            if ((field == Field.YEAR || field == Field.COPIES) && d != Math.floor(d)) throw new NumberFormatException();
            return d == Math.floor(d) ? Long.toString((long) d) : Double.toString(d);
        } catch (NumberFormatException e) {
            String what = switch (field) {
                case PRICE -> "Price must be euro, like p:1-10 or p<0.5";
                case YEAR -> "Year must be a year, like y:2020 or y:2010-2015";
                case COPIES -> "Copies must be a whole number, like own:2 or own>=1";
                default -> "Mana value must be a number, like mv:3, mv:2-4 or mv<=2";
            };
            throw new IllegalArgumentException(what + " (got \"" + v + "\")");
        }
    }

    /** Canonical WUBRG letters; "" for colourless, {@link #MULTI} for multicoloured. */
    private static String colors(String v) {
        String s = v.toLowerCase(Locale.ROOT).strip();
        if (s.equals("c") || s.equals("colorless") || s.equals("colourless")) return "";
        if (s.equals("m") || s.equals("multi") || s.equals("multicolor") || s.equals("multicolour")) return MULTI;
        if (COLOR_WORDS.containsKey(s)) return COLOR_WORDS.get(s);
        StringBuilder out = new StringBuilder();
        for (char ch : WUBRG.toCharArray()) {
            if (s.indexOf(Character.toLowerCase(ch)) >= 0) out.append(ch);
        }
        String allowed = "wubrg";
        boolean onlyLetters = s.chars().allMatch(ch -> allowed.indexOf(ch) >= 0);
        if (out.isEmpty() || !onlyLetters) {
            throw new IllegalArgumentException("Unknown colour \"" + v + "\". Use letters w u b r g (e.g. c:rg), "
                    + "a colour name, c for colourless or m for multicoloured");
        }
        return out.toString();
    }
}
