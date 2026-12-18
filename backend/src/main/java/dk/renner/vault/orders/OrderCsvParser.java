package dk.renner.vault.orders;

import dk.renner.vault.shared.Money;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.Reader;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Reads a Cardmarket "Purchased Orders" / "Purchased Shipments" CSV. Pure: no database, easy to test. */
public final class OrderCsvParser {
    private OrderCsvParser() {}

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setDelimiter(';').setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).setTrim(true).get();

    public static List<ParsedOrder> parse(Reader reader) throws IOException {
        List<ParsedOrder> orders = new ArrayList<>();
        try (CSVParser csv = CSVParser.parse(reader, FORMAT)) {
            for (CSVRecord r : csv) {
                orders.add(parseRecord(r));
            }
        }
        return orders;
    }

    private static ParsedOrder parseRecord(CSVRecord r) {
        String orderId = r.get("OrderID");
        String[] descriptions = r.get("Description").split(" \\| ");
        String[] productIds = r.get("Product ID").split("\\|");
        String[] names = r.isMapped("Localized Product Name") ? r.get("Localized Product Name").split(" \\| ") : new String[0];
        if (descriptions.length != productIds.length) {
            throw new IllegalArgumentException("Order " + orderId + ": " + descriptions.length
                    + " articles but " + productIds.length + " product ids");
        }

        List<ParsedLine> lines = new ArrayList<>();
        for (int i = 0; i < descriptions.length; i++) {
            String localized = names.length == descriptions.length ? names[i] : null;
            lines.add(ArticleDescriptionParser.parse(i + 1, Integer.parseInt(productIds[i].trim()), descriptions[i], localized));
        }

        return new ParsedOrder(
                orderId,
                r.get("Username"),
                r.get("Country"),
                LocalDateTime.parse(r.get("Date of Purchase"), DATE),
                Integer.parseInt(r.get("Article Count")),
                Money.parseCents(r.get("Merchandise Value")),
                Money.parseCents(r.get("Shipment Costs")),
                Money.parseCents(r.get("Trustee service fee")),
                Money.parseCents(r.get("Total Value")),
                r.get("Currency"),
                lines);
    }
}
