package dk.renner.vault.prices;

import dk.renner.vault.ingest.FileImporter;
import dk.renner.vault.ingest.FileKind;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * A price guide is identified by its createdAt date: two downloads on the same day are the same snapshot,
 * so only the first is stored.
 */
@Component
public class PriceGuideImporter implements FileImporter {
    private static final int BATCH = 5_000;
    private final PriceRepository prices;

    public PriceGuideImporter(PriceRepository prices) {
        this.prices = prices;
    }

    @Override
    public FileKind kind() {
        return FileKind.PRICE_GUIDE;
    }

    @Override
    public Counts importFile(Path file, long sourceFileId) {
        var state = new Object() {
            LocalDate date;
            String createdAt;
            boolean duplicate;
            int count;
            final List<PriceGuideReader.Row> batch = new ArrayList<>(BATCH);
        };
        try (InputStream in = dk.renner.vault.shared.Inputs.open(file)) {
            PriceGuideReader.read(in, header -> {
                state.date = header.guideDate();
                state.createdAt = header.createdAt();
                state.duplicate = prices.snapshotExists(state.date);
                return !state.duplicate;
            }, row -> {
                state.batch.add(row);
                state.count++;
                if (state.batch.size() == BATCH) {
                    prices.insertPoints(state.date, state.batch);
                    state.batch.clear();
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (state.duplicate) {
            return new Counts(0, 1, "Prices for " + state.date + " were already imported from another file");
        }
        prices.insertPoints(state.date, state.batch);
        prices.insertSnapshot(state.date, state.createdAt, sourceFileId, state.count);
        return new Counts(state.count, 0, "Prices for " + state.date + " (" + state.count + " products)");
    }
}
