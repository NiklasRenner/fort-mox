package dk.renner.vault.scans.recognition;

import dk.renner.vault.scans.recognition.CardRecognizer.Candidate;
import dk.renner.vault.scans.recognition.CardRecognizer.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CardRecognizerTest {
    static Candidate cand(String id, String oracle, int inliers) {
        return new Candidate(new ReferenceCards.Card(id, oracle, "Card " + oracle, "set", "Set", "1", null, "nonfoil"),
                inliers, 0.5f, null);
    }

    @Test
    void sureWhenTheWinnerScoresHigh() {
        var r = CardRecognizer.decide(List.of(cand("a", "x", 200), cand("b", "y", 40)), 10, 5);
        assertThat(r.verdict()).isEqualTo(Verdict.SURE);
        assertThat(r.best().card().id()).isEqualTo("a");
        assertThat(r.printings()).isEmpty();
        assertThat(r.others()).extracting(c -> c.card().id()).containsExactly("b");
    }

    @Test
    void sameArtPrintingsThatScoreCloseAreOfferedAsAChoice() {
        var r = CardRecognizer.decide(List.of(cand("ltr", "x", 334), cand("hoc", "x", 321), cand("other", "x", 120)), 10, 5);
        assertThat(r.printings()).extracting(c -> c.card().id()).containsExactly("hoc");
        assertThat(r.others()).extracting(c -> c.card().id()).containsExactly("other");
    }

    @Test
    void notSureWhenAnotherCardScoresClose() {
        var r = CardRecognizer.decide(List.of(cand("a", "x", 100), cand("b", "y", 70)), 10, 5);
        assertThat(r.verdict()).isEqualTo(Verdict.MAYBE);
        assertThat(r.best().card().id()).isEqualTo("a");
    }

    @Test
    void onlyCardShapedOutlinesCount() {
        var card = new org.opencv.core.Point[]{p(100, 100), p(400, 110), p(390, 520), p(95, 510)};
        assertThat(CardRecognizer.plausibleCard(card, 1000, 1000)).isTrue();
        var twisted = new org.opencv.core.Point[]{p(100, 100), p(390, 520), p(400, 110), p(95, 510)};
        assertThat(CardRecognizer.plausibleCard(twisted, 1000, 1000)).isFalse();
        var tiny = new org.opencv.core.Point[]{p(100, 100), p(110, 100), p(110, 114), p(100, 114)};
        assertThat(CardRecognizer.plausibleCard(tiny, 1000, 1000)).isFalse();
        var sliver = new org.opencv.core.Point[]{p(100, 100), p(900, 100), p(900, 160), p(100, 160)};
        assertThat(CardRecognizer.plausibleCard(sliver, 1000, 1000)).isFalse();
    }

    static org.opencv.core.Point p(double x, double y) {
        return new org.opencv.core.Point(x, y);
    }

    @Test
    void maybeInTheMiddleAndNoneBelow() {
        assertThat(CardRecognizer.decide(List.of(cand("a", "x", 75)), 10, 5).verdict()).isEqualTo(Verdict.MAYBE);
        var none = CardRecognizer.decide(List.of(cand("a", "x", 40)), 10, 5);
        assertThat(none.verdict()).isEqualTo(Verdict.NONE);
        assertThat(none.best()).isNull();
        assertThat(CardRecognizer.decide(List.of(), 10, 5).verdict()).isEqualTo(Verdict.NONE);
    }
}
