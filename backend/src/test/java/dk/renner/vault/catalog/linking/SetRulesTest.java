package dk.renner.vault.catalog.linking;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SetRulesTest {
    @Test
    void bundledRulesLoad() {
        SetRules rules = SetRules.load();
        assertThat(rules.sets(SetRules.Kind.SPECIAL_FOIL_LISTING)).containsExactly("m3c", "fic", "msc");
        assertThat(rules.sets(SetRules.Kind.ETCHED_LISTING)).containsExactly("mh2", "sta");
        assertThat(rules.of(SetRules.Kind.ETCHED_LISTING).get(1).note()).contains("V.4 Japanese etched");
        assertThat(rules.withdrawn()).hasSize(7);
    }

    @Test
    void aRuleMustMatchOnDataItsKindSupports() {
        String yaml = """
                rules:
                  - kind: ETCHED_LISTING
                    sets: [mh2]
                    matchOn: PRICES
                """;
        assertThatThrownBy(() -> SetRules.parse(yaml.getBytes(StandardCharsets.UTF_8)))
                .hasStackTraceContaining("ETCHED_LISTING rules can match on [PRODUCT_ID_ORDER], not PRICES");
    }

    @Test
    void typosAreErrorsNotSilentlyIgnored() {
        String yaml = """
                rules:
                  - kind: ETCHED_LISTING
                    set: [mh2]
                    matchOn: PRODUCT_ID_ORDER
                """;
        assertThatThrownBy(() -> SetRules.parse(yaml.getBytes(StandardCharsets.UTF_8))).isInstanceOf(RuntimeException.class);
    }
}
