package dk.renner.vault.catalog;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TreatmentsTest {
    @Test
    void picksTheFoilTreatmentFromScryfallPromoTypes() {
        assertThat(Treatments.foilTreatment("silverfoil,scroll,universesbeyond,boosterfun")).isEqualTo("silverfoil");
        assertThat(Treatments.foilTreatment("surgefoil,universesbeyond")).isEqualTo("surgefoil");
        assertThat(Treatments.foilTreatment("prerelease,datestamped")).isNull();
        assertThat(Treatments.foilTreatment(null)).isNull();
    }

    @Test
    void labelsInSql() {
        assertThat(Treatments.labelSql("x")).startsWith("(CASE x ").contains("WHEN 'ripplefoil' THEN 'ripple foil'").endsWith(" ELSE 'foil' END)");
    }
}
