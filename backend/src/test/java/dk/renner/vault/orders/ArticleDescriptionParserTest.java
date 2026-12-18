package dk.renner.vault.orders;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ArticleDescriptionParserTest {

    @Test
    void parsesStandardSingle() {
        var l = ArticleDescriptionParser.parse(1, 807213,
                "1x The Aetherspark (Aetherdrift) - 231 - Mythic - NM - English - 11,98 EUR", "The Aetherspark");
        assertThat(l.quantity()).isEqualTo(1);
        assertThat(l.name()).isEqualTo("The Aetherspark");
        assertThat(l.expansion()).isEqualTo("Aetherdrift");
        assertThat(l.collectorNumber()).isEqualTo("231");
        assertThat(l.rarity()).isEqualTo("Mythic");
        assertThat(l.condition()).isEqualTo("NM");
        assertThat(l.language()).isEqualTo("English");
        assertThat(l.foil()).isFalse();
        assertThat(l.unitPriceCents()).isEqualTo(1198);
        assertThat(l.kind()).isEqualTo(ParsedLine.Kind.SINGLE);
    }

    @Test
    void parsesVersionedFoilWithNestedParentheses() {
        var l = ArticleDescriptionParser.parse(1, 1,
                "1x Swamp (V.1) (Universes Beyond: Fallout) - 321 - Land - NM - English - Foil - 0,45 EUR", null);
        assertThat(l.name()).isEqualTo("Swamp (V.1)");
        assertThat(l.expansion()).isEqualTo("Universes Beyond: Fallout");
        assertThat(l.foil()).isTrue();
        assertThat(l.unitPriceCents()).isEqualTo(45);
    }

    @Test
    void parsesCardWithoutCollectorNumber() {
        var l = ArticleDescriptionParser.parse(2, 7756, "1x Narwhal (Homelands) - Rare - NM - English - 0,95 EUR", null);
        assertThat(l.collectorNumber()).isNull();
        assertThat(l.rarity()).isEqualTo("Rare");
        assertThat(l.expansion()).isEqualTo("Homelands");
    }

    @Test
    void parsesMultipleQuantityAndModifiers() {
        var l = ArticleDescriptionParser.parse(1, 1,
                "4x Island (Test) - 300 - Land - EX - German - Foil - Signed - Altered - 1.234,50 EUR", null);
        assertThat(l.quantity()).isEqualTo(4);
        assertThat(l.language()).isEqualTo("German");
        assertThat(l.foil()).isTrue();
        assertThat(l.signed()).isTrue();
        assertThat(l.altered()).isTrue();
        assertThat(l.unitPriceCents()).isEqualTo(123450);
    }

    @Test
    void treatsSealedAndAccessoriesAsOther() {
        var l = ArticleDescriptionParser.parse(1, 401874, "2x 100 KMC Perfect Sized Sleeves (Version 2) - English - 2,89 EUR", null);
        assertThat(l.kind()).isEqualTo(ParsedLine.Kind.OTHER);
        assertThat(l.quantity()).isEqualTo(2);
        assertThat(l.name()).isEqualTo("100 KMC Perfect Sized Sleeves");
        assertThat(l.unitPriceCents()).isEqualTo(289);
    }

    @Test
    void localizedNameWinsOverParsedName() {
        var l = ArticleDescriptionParser.parse(1, 1, "1x Ditto  (Pokémon GO) - 053 - Holo Rare  - NM - English - 1,49 EUR", "Ditto");
        assertThat(l.name()).isEqualTo("Ditto");
        assertThat(l.rarity()).isEqualTo("Holo Rare");
        assertThat(l.kind()).isEqualTo(ParsedLine.Kind.SINGLE);
    }
}
