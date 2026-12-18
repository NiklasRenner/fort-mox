package dk.renner.vault.catalog;

import dk.renner.vault.catalog.linking.*;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * A short summary of everything the product table is built from: the input tables, the linking code and
 * linking-rules.yaml. CardLinker stores it after each rebuild and skips the rebuild at startup when it hasn't changed.
 * Anything new the rules read must be added here, or a change to it would only show after the next import.
 */
final class LinkFingerprint {
    /** The classes whose code decides the links; a changed rule changes their bytes. */
    private static final List<Class<?>> CODE = List.of(
            CardLinker.class, CardNames.class, Treatments.class, LinkMethod.class,
            Products.class, ExpansionAnchors.class, NameMatching.class, SecondListings.class, SpecialPrintings.class,
            Visibility.class, Finishes.class, SetRules.class, SetRules.Kind.class, SetRules.MatchOn.class);

    /**
     * Cheap summaries of what the links are built from. Each part only changes when the links could: a Scryfall or
     * product-list download that brings nothing new, a price guide that only moves prices, or adding another copy of
     * a card you already have, leave it as it is.
     */
    private static final String INPUTS = """
            SELECT (SELECT COUNT(*) || '/' || COALESCE(MAX(id_product), 0) || '/' || COALESCE(SUM(id_expansion), 0) FROM cm_product)
                || '|' || COALESCE((SELECT value FROM app_state WHERE key = 'scryfall.contentHash'), '')
                -- prices: only which products ever had a non-foil / foil price (flags only turn on, so sums move)
                || '|' || (SELECT COUNT(*) || '/' || COALESCE(SUM(has_nonfoil), 0) || '/' || COALESCE(SUM(has_foil), 0)
                           FROM price_evidence)
                || '|' || (SELECT COUNT(*) || '/' || COALESCE(MAX(id), 0) FROM order_line)
                -- your collection: which products are in it (owned cards are never hidden), not how many copies
                || '|' || (SELECT COUNT(*) || '/' || COALESCE(SUM(id_product), 0) FROM (SELECT DISTINCT id_product FROM collection_item))
                || '|' || (SELECT COALESCE(group_concat(id_product || ':' || scryfall_id, ';'), '')
                               FROM (SELECT id_product, scryfall_id FROM link_override ORDER BY id_product))
            """;

    private LinkFingerprint() {}

    static String compute(JdbcClient jdbc) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(jdbc.sql(INPUTS).query(String.class).single().getBytes(StandardCharsets.UTF_8));
            sha.update(SetRules.bytes());
            for (Class<?> c : CODE) sha.update(classBytes(c));
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] classBytes(Class<?> c) {
        String resource = "/" + c.getName().replace('.', '/') + ".class";
        try (InputStream in = c.getResourceAsStream(resource)) {
            return in == null ? c.getName().getBytes(StandardCharsets.UTF_8) : in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
