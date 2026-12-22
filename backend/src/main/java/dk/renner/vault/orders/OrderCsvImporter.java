package dk.renner.vault.orders;

import dk.renner.vault.ingest.FileImporter;
import dk.renner.vault.ingest.FileKind;
import dk.renner.vault.shared.Inputs;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Orders are de-duplicated by Cardmarket's OrderID, so overlapping exports never double count. */
@Component
public class OrderCsvImporter implements FileImporter {
    private final OrderRepository orders;

    public OrderCsvImporter(OrderRepository orders) {
        this.orders = orders;
    }

    @Override
    public FileKind kind() {
        return FileKind.ORDER_CSV;
    }

    @Override
    public Counts importFile(Path file, long sourceFileId) {
        try (Reader reader = new InputStreamReader(Inputs.open(file), StandardCharsets.UTF_8)) {
            int added = 0, duplicates = 0, articles = 0;
            for (ParsedOrder order : OrderCsvParser.parse(reader)) {
                if (orders.exists(order.orderId())) {
                    duplicates++;
                    continue;
                }
                orders.insert(order, sourceFileId);
                added++;
                articles += order.lines().size();
            }
            String msg = added + " new orders (" + articles + " articles)"
                    + (duplicates > 0 ? ", " + duplicates + " already imported" : "");
            return new Counts(added, duplicates, msg);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
