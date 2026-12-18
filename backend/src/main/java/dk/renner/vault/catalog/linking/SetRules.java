package dk.renner.vault.catalog.linking;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The set-specific linking rules in linking-rules.yaml (bundled with the app): which sets sell extra listings of a
 * printing, what they are, and what data tells them apart. The code for each {@link Kind} is in this package.
 */
public record SetRules(List<Rule> rules, List<String> withdrawn) {
    public static final String RESOURCE = "/linking-rules.yaml";

    /** What data a rule tells the listings apart by. */
    public enum MatchOn {
        /** Which finishes Cardmarket has ever priced a listing in (only foil, only non-foil). */
        PRICES,
        /** Cardmarket product id order, paired with Scryfall collector number order. */
        PRODUCT_ID_ORDER,
        /** The set has just one printing of the name. */
        ONLY_PRINTING
    }

    /** What the extra listings are, and which {@link MatchOn} each kind's code supports. */
    public enum Kind {
        /** A regular card's special foil (ripple, surge, ...) sold as its own listing: SpecialPrintings.linkSpecialFoils. */
        SPECIAL_FOIL_LISTING(MatchOn.PRICES),
        /** A silver foil and its non-foil sold as two listings: SpecialPrintings.linkSilverFoils / linkSilverFoilSiblings. */
        SILVER_FOIL_VERSION(MatchOn.PRICES),
        /** The etched foil of a printing sold as its own listing: SpecialPrintings.linkEtchedListings. */
        ETCHED_LISTING(MatchOn.PRODUCT_ID_ORDER),
        /** The List's printing sold under other expansions: SecondListings.linkListReprints. */
        LIST_REPRINT(MatchOn.ONLY_PRINTING);

        final Set<MatchOn> supported;

        Kind(MatchOn first, MatchOn... more) {
            this.supported = EnumSet.of(first, more);
        }
    }

    public record Rule(Kind kind, List<String> sets, MatchOn matchOn, String note, String why) {}

    public SetRules {
        rules = rules == null ? List.of() : List.copyOf(rules);
        withdrawn = withdrawn == null ? List.of() : List.copyOf(withdrawn);
        for (Rule r : rules) {
            if (r.kind() == null || r.sets() == null || r.sets().isEmpty() || r.matchOn() == null)
                throw new IllegalArgumentException("A linking rule needs kind, sets and matchOn: " + r);
            if (!r.kind().supported.contains(r.matchOn()))
                throw new IllegalArgumentException(r.kind() + " rules can match on " + r.kind().supported + ", not " + r.matchOn());
        }
    }

    /** The rules of one kind, in file order. */
    public List<Rule> of(Kind kind) {
        return rules.stream().filter(r -> r.kind() == kind).toList();
    }

    /** Every set the rules of one kind apply to. */
    public List<String> sets(Kind kind) {
        return of(kind).stream().flatMap(r -> r.sets().stream()).distinct().toList();
    }

    public static SetRules load() {
        return parse(bytes());
    }

    static SetRules parse(byte[] yaml) {
        return YAMLMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build()
                .readValue(yaml, SetRules.class);
    }

    /** The file as bundled (also part of the linker's fingerprint, so editing it re-links). */
    public static byte[] bytes() {
        try (InputStream in = SetRules.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException(RESOURCE + " is missing");
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
