package dk.renner.vault.scans.recognition;

import dk.renner.vault.scans.recognition.CardRecognizer.Candidate;
import dk.renner.vault.scans.recognition.CardRecognizer.Verdict;
import org.junit.jupiter.api.Test;
import org.opencv.core.Point;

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
    void openVersionsAreTheOnesToAskAboutSuggestedFirst() {
        var r = CardRecognizer.decide(List.of(cand("ltr", "x", 334), cand("hoc", "x", 321), cand("other", "x", 120)), 10, 5);
        assertThat(r.openVersions()).extracting(ReferenceCards.Card::id).containsExactly("ltr", "hoc");
        assertThat(new CardRecognizer.Result(r.verdict(), r.best(), r.printings(), r.others(), 10, 5, true).openVersions()).isEmpty();
        assertThat(CardRecognizer.decide(List.of(cand("a", "x", 200)), 10, 5).openVersions()).isEmpty();
    }

    @Test
    void theOtherFaceOfTheWinnerIsNotListedAgain() {
        var front = cand("a", "x", 300);
        var back = new Candidate(new ReferenceCards.Card("a", "x", "Card x", "set", "Set", "1", null, "nonfoil", true), 120, 0.4f, null);
        var r = CardRecognizer.decide(List.of(front, back, cand("b", "y", 40)), 10, 5);
        assertThat(r.printings()).isEmpty();
        assertThat(r.others()).extracting(c -> c.card().id()).containsExactly("b");
    }

    @Test
    void backFacesHaveTheirOwnIndexIdOfTheSameLength() {
        String id = "24d4f26e-7f96-4b38-867e-4fac819b2679";
        String key = ReferenceCards.backKey(id);
        assertThat(key).hasSameSizeAs(id).isNotEqualTo(id);
        assertThat(ReferenceCards.isBack(key)).isTrue();
        assertThat(ReferenceCards.isBack(id)).isFalse();
        assertThat(ReferenceCards.printingOf(key)).isEqualTo(id);
        assertThat(ReferenceCards.printingOf(id)).isEqualTo(id);
    }

    @Test
    void notSureWhenAnotherCardScoresClose() {
        var r = CardRecognizer.decide(List.of(cand("a", "x", 100), cand("b", "y", 70)), 10, 5);
        assertThat(r.verdict()).isEqualTo(Verdict.MAYBE);
        assertThat(r.best().card().id()).isEqualTo("a");
    }

    @Test
    void onlyCardShapedOutlinesCount() {
        var card = new Point[]{p(100, 100), p(400, 110), p(390, 520), p(95, 510)};
        assertThat(CardRecognizer.plausibleCard(card, 1000, 1000)).isTrue();
        var twisted = new Point[]{p(100, 100), p(390, 520), p(400, 110), p(95, 510)};
        assertThat(CardRecognizer.plausibleCard(twisted, 1000, 1000)).isFalse();
        var tiny = new Point[]{p(100, 100), p(110, 100), p(110, 114), p(100, 114)};
        assertThat(CardRecognizer.plausibleCard(tiny, 1000, 1000)).isFalse();
        var sliver = new Point[]{p(100, 100), p(900, 100), p(900, 160), p(100, 160)};
        assertThat(CardRecognizer.plausibleCard(sliver, 1000, 1000)).isFalse();
    }

    static Point p(double x, double y) {
        return new Point(x, y);
    }

    @Test
    void maybeInTheMiddleAndNoneBelow() {
        assertThat(CardRecognizer.decide(List.of(cand("a", "x", 75)), 10, 5).verdict()).isEqualTo(Verdict.MAYBE);
        var none = CardRecognizer.decide(List.of(cand("a", "x", 40)), 10, 5);
        assertThat(none.verdict()).isEqualTo(Verdict.NONE);
        assertThat(none.best()).isNull();
        assertThat(CardRecognizer.decide(List.of(), 10, 5).verdict()).isEqualTo(Verdict.NONE);
    }

    static List<CardNameMatch.Hit> read(String name, double score) {
        return List.of(new CardNameMatch.Hit(name, score));
    }

    @Test
    void aReadNameMakesACheckSure() {
        var checked = List.of(cand("a", "x", 80), cand("b", "y", 30));
        assertThat(CardRecognizer.decide(checked, 10, 5).verdict()).isEqualTo(Verdict.MAYBE);
        assertThat(CardRecognizer.decide(checked, 10, 5, read("Card x", 0.95)).verdict()).isEqualTo(Verdict.SURE);
    }

    @Test
    void aReadNameTurnsAWeakMatchIntoACheck() {
        var checked = List.of(cand("a", "x", 35), cand("b", "y", 12));
        assertThat(CardRecognizer.decide(checked, 10, 5).verdict()).isEqualTo(Verdict.NONE);
        var r = CardRecognizer.decide(checked, 10, 5, read("Card x", 0.95));
        assertThat(r.verdict()).isEqualTo(Verdict.MAYBE);
        assertThat(r.best().card().id()).isEqualTo("a");
    }

    @Test
    void aReadNameNeverHelpsAnotherCardOrAPoorReadingOrACloseRace() {
        var checked = List.of(cand("a", "x", 80), cand("b", "y", 30));
        // the name read is another card's
        assertThat(CardRecognizer.decide(checked, 10, 5, read("Card y", 1)).verdict()).isEqualTo(Verdict.MAYBE);
        // the name was only roughly read
        assertThat(CardRecognizer.decide(checked, 10, 5, read("Card x", 0.8)).verdict()).isEqualTo(Verdict.MAYBE);
        // another card is nearly as good in the picture
        var close = List.of(cand("a", "x", 80), cand("b", "y", 60));
        assertThat(CardRecognizer.decide(close, 10, 5, read("Card x", 1)).verdict()).isEqualTo(Verdict.MAYBE);
        // too weak in the picture, even with the name
        assertThat(CardRecognizer.decide(List.of(cand("a", "x", 20)), 10, 5, read("Card x", 1)).verdict()).isEqualTo(Verdict.NONE);
    }
}
