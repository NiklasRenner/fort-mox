package dk.renner.vault.scans.recognition;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CardNameMatchTest {
    final CardNameMatch names = new CardNameMatch(List.of("Scalding Tarn", "Scalding Viper", "Run Away Together",
            "Caesar, Legion's Emperor", "Fling", "Lórien Revealed", "Pinnacle Monk // Mystic Peak", "Island"));

    List<String> match(String line) {
        return names.match(line, 3).stream().map(CardNameMatch.Hit::name).toList();
    }

    @Test
    void readsThroughMissingSpacesAndAMisreadLetter() {
        assertThat(match("RunAwayTogether")).containsExactly("Run Away Together");
        assertThat(match("Scaiding Tarn")).containsExactly("Scalding Tarn");
        assertThat(match("Scalding Tar")).first().isEqualTo("Scalding Tarn");
        assertThat(match("Lorien Revealed")).containsExactly("Lórien Revealed");
    }

    @Test
    void aLongPieceOfANameCounts() {
        assertThat(match("Legion's Emperor")).containsExactly("Caesar, Legion's Emperor");
    }

    @Test
    void eitherFaceOfADoubleFacedCard() {
        assertThat(match("Mystic Peak")).containsExactly("Pinnacle Monk // Mystic Peak");
    }

    @Test
    void rulesTextAndShortWordsAreNotNames() {
        assertThat(match("Search your library for an Island")).isEmpty();
        assertThat(match("Land")).isEmpty();
        assertThat(match("Pay 1 life, Sacrifice this land")).isEmpty();
    }

    @Test
    void exactlyTheEdgeOfAlikeIsStillAlike() {
        // 10 letters, 2 edits = 0.8: counts; 3 edits doesn't
        var n = new CardNameMatch(List.of("Abcdefghij"));
        assertThat(n.match("Abcdefghxx", 3)).hasSize(1);
        assertThat(n.match("Abcdefgxxx", 3)).isEmpty();
    }
}
