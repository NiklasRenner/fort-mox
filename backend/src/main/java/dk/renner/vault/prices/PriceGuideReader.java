package dk.renner.vault.prices;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.json.JsonFactory;

import java.io.InputStream;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Streams a Cardmarket price guide (≈130k products, ≈25 MB) without loading it all into memory.
 * Pure: no database.
 */
public final class PriceGuideReader {
    private PriceGuideReader() {}

    private static final JsonFactory JSON = new JsonFactory();
    private static final DateTimeFormatter CREATED_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXX");

    public record Header(String createdAt, LocalDate guideDate) {}

    /** One product's prices in euro cents; null where Cardmarket had no value. */
    public record Row(int idProduct, Long low, Long trend, Long avg, Long avg1, Long avg7, Long avg30,
                      Long lowFoil, Long trendFoil, Long avgFoil, Long avg1Foil, Long avg7Foil, Long avg30Foil) {}

    /**
     * Calls {@code onHeader} once (before any rows; the guide lists createdAt first) and {@code onRow} per product.
     * {@code onHeader} returns false to stop early, e.g. when that date is already imported.
     */
    public static void read(InputStream in, Predicate<Header> onHeader, Consumer<Row> onRow) {
        try (JsonParser p = JSON.createParser(ObjectReadContext.empty(), in)) {
            expect(p.nextToken(), JsonToken.START_OBJECT);
            String createdAt = null;
            boolean headerSent = false;
            while (p.nextToken() == JsonToken.PROPERTY_NAME) {
                String field = p.currentName();
                p.nextToken();
                switch (field) {
                    case "createdAt" -> createdAt = p.getValueAsString();
                    case "priceGuides" -> {
                        if (!headerSent) {
                            if (!onHeader.test(header(createdAt))) return;
                            headerSent = true;
                        }
                        expect(p.currentToken(), JsonToken.START_ARRAY);
                        while (p.nextToken() == JsonToken.START_OBJECT) {
                            onRow.accept(readRow(p));
                        }
                    }
                    default -> p.skipChildren();
                }
            }
            if (!headerSent) onHeader.test(header(createdAt));
        }
    }

    static Header header(String createdAt) {
        if (createdAt == null) throw new IllegalArgumentException("Price guide has no createdAt");
        return new Header(createdAt, OffsetDateTime.parse(createdAt, CREATED_AT).toLocalDate());
    }

    private static Row readRow(JsonParser p) {
        int id = 0;
        Long[] v = new Long[12];
        while (p.nextToken() == JsonToken.PROPERTY_NAME) {
            String field = p.currentName();
            JsonToken t = p.nextToken();
            Long cents = (t == JsonToken.VALUE_NUMBER_FLOAT || t == JsonToken.VALUE_NUMBER_INT)
                    ? Math.round(p.getDoubleValue() * 100.0) : null;
            if (cents != null && cents == 0) cents = null; // Cardmarket writes 0 when there is no price
            switch (field) {
                case "idProduct" -> id = p.getIntValue();
                case "low" -> v[0] = cents;
                case "trend" -> v[1] = cents;
                case "avg" -> v[2] = cents;
                case "avg1" -> v[3] = cents;
                case "avg7" -> v[4] = cents;
                case "avg30" -> v[5] = cents;
                case "low-foil" -> v[6] = cents;
                case "trend-foil" -> v[7] = cents;
                case "avg-foil" -> v[8] = cents;
                case "avg1-foil" -> v[9] = cents;
                case "avg7-foil" -> v[10] = cents;
                case "avg30-foil" -> v[11] = cents;
                default -> p.skipChildren();
            }
        }
        return new Row(id, v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], v[10], v[11]);
    }

    private static void expect(JsonToken actual, JsonToken expected) {
        if (actual != expected) throw new IllegalArgumentException("Expected " + expected + " but got " + actual);
    }
}
