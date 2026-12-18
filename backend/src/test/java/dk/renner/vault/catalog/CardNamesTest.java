package dk.renner.vault.catalog;

import org.junit.jupiter.api.Test;

import static dk.renner.vault.catalog.CardNames.*;
import static org.assertj.core.api.Assertions.assertThat;

class CardNamesTest {
    @Test
    void scryfallNamesByFrontFace() {
        assertThat(scryfallMatchName("Fire // Ice")).isEqualTo("fire");
        assertThat(scryfallMatchName("Lightning Bolt")).isEqualTo("lightning bolt");
    }

    @Test
    void cardmarketVersionsAndTokens() {
        assertThat(cardmarketBase("Swamp (V.2)")).isEqualTo("swamp");
        assertThat(version("Swamp (V.12)")).isEqualTo(12);
        assertThat(version("Swamp")).isNull();
        assertThat(isToken("Angel Token (White 4/4)")).isTrue();
        assertThat(cardmarketMatchName("Angel Token (White 4/4)")).isEqualTo("angel");
        assertThat(cardmarketMatchName("Fire // Ice (V.1)")).isEqualTo("fire");
        assertThat(isToken("Tokenize")).isFalse();
    }

    @Test
    void kinds() {
        assertThat(nameKind("Soldier Token (White 1/1)")).isEqualTo(Kind.TOKEN);
        assertThat(nameKind("Emblem Elspeth")).isEqualTo(Kind.TOKEN);
        assertThat(nameKind("Poison Counter")).isEqualTo(Kind.TOKEN);
        assertThat(nameKind("Magic Online Code (Something)")).isEqualTo(Kind.NON_CARD);
        assertThat(nameKind("Bounty: Lost Cache")).isEqualTo(Kind.NON_CARD);
        assertThat(nameKind("Art Series: Swamp")).isEqualTo(Kind.ART_SERIES);
        assertThat(nameKind("Lightning Bolt")).isEqualTo(Kind.CARD);
        assertThat(scryfallKind("Token Creature — Angel", "token")).isEqualTo(Kind.TOKEN);
        assertThat(scryfallKind(null, "emblem")).isEqualTo(Kind.TOKEN);
        assertThat(scryfallKind("Creature — Angel", "art_series")).isEqualTo(Kind.ART_SERIES);
        assertThat(scryfallKind("Creature — Angel", "normal")).isEqualTo(Kind.CARD);
    }
}
