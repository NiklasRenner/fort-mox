package dk.renner.vault.prices;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PriceGuideReaderTest {

    @Test
    void readsHeaderAndRowsInCents() {
        List<PriceGuideReader.Row> rows = new ArrayList<>();
        var header = new PriceGuideReader.Header[1];
        PriceGuideReader.read(getClass().getResourceAsStream("/fixtures/guide-2026-07-01.json"),
                h -> { header[0] = h; return true; }, rows::add);

        assertThat(header[0].guideDate()).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(rows).hasSize(3);
        var bolt = rows.getFirst();
        assertThat(bolt.idProduct()).isEqualTo(5001);
        assertThat(bolt.trend()).isEqualTo(100L);
        assertThat(bolt.trendFoil()).isEqualTo(400L);
        assertThat(bolt.avgFoil()).isNull();
    }

    @Test
    void stopsWhenHeaderIsRejected() {
        List<PriceGuideReader.Row> rows = new ArrayList<>();
        PriceGuideReader.read(getClass().getResourceAsStream("/fixtures/guide-2026-07-01.json"), h -> false, rows::add);
        assertThat(rows).isEmpty();
    }
}
