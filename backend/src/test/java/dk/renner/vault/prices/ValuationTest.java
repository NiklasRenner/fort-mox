package dk.renner.vault.prices;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ValuationTest {
    @Test
    void aCopyIsWorthItsOwnFinishFallingBackToTheOther() {
        assertThat(Valuation.copyValue(100L, 500L, false)).isEqualTo(100L);
        assertThat(Valuation.copyValue(100L, 500L, true)).isEqualTo(500L);
        // foil-only printing: no non-foil value
        assertThat(Valuation.copyValue(null, 500L, false)).isEqualTo(500L);
        // a foil copy of a printing without a foil price
        assertThat(Valuation.copyValue(100L, null, true)).isEqualTo(100L);
        assertThat(Valuation.copyValue(null, null, true)).isNull();
    }

    @Test
    void theSqlVersionReadsTheSameColumns() {
        assertThat(Valuation.copyValueSql("ci.foil = 1", "v", "vf"))
                .isEqualTo("(CASE WHEN ci.foil = 1 THEN COALESCE(vf, v) ELSE COALESCE(v, vf) END)");
    }
}
