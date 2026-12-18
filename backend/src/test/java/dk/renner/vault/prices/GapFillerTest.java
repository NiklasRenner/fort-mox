package dk.renner.vault.prices;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GapFillerTest {
    private static PricePoint p(String date, Long... v) {
        return new PricePoint(LocalDate.parse(date), v, false);
    }

    @Test
    void interpolatesMissingDaysLinearly() {
        var filled = GapFiller.fill(List.of(p("2026-07-01", 100L), p("2026-07-05", 200L)));
        assertThat(filled).extracting(x -> x.date().toString())
                .containsExactly("2026-07-01", "2026-07-02", "2026-07-03", "2026-07-04", "2026-07-05");
        assertThat(filled).extracting(x -> x.values()[0]).containsExactly(100L, 125L, 150L, 175L, 200L);
        assertThat(filled).extracting(PricePoint::estimated).containsExactly(false, true, true, true, false);
    }

    @Test
    void leavesNullWhenEitherSideIsUnknown() {
        var filled = GapFiller.fill(List.of(p("2026-07-01", 100L, null), p("2026-07-03", 300L, 50L)));
        assertThat(filled.get(1).values()).containsExactly(200L, null);
    }

    @Test
    void doesNotInventDaysOutsideTheKnownRange() {
        assertThat(GapFiller.fill(List.of(p("2026-07-01", 1L)))).hasSize(1);
        assertThat(GapFiller.fill(List.of())).isEmpty();
    }

    @Test
    void consecutiveDaysAreUnchanged() {
        var known = List.of(p("2026-07-01", 1L), p("2026-07-02", 2L));
        assertThat(GapFiller.fill(known)).isEqualTo(known);
    }
}
