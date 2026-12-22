package dk.renner.vault.scans.recognition;

import dk.renner.vault.AppTest;
import dk.renner.vault.scans.recognition.CardRecognizer.Candidate;
import dk.renner.vault.scans.recognition.CardRecognizer.Result;
import dk.renner.vault.scans.recognition.CardRecognizer.Verdict;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Regular card or stamped promo, and which reprint: drawn cards stand in for the photos and the Scryfall images. */
class VersionPickerTest extends AppTest {
    private static final double[] WHOLE_FRAME = {0, 0, 1, 0, 1, 1, 0, 1};

    @Autowired ReferenceCards cards;
    private final Map<String, Mat> pictures = new HashMap<>();
    private VersionPicker picker;

    @BeforeEach
    void setUp() {
        OpenCv.load();
        jdbc.sql("DELETE FROM scryfall_card").update();
        picker = new VersionPicker(cards, new ReferenceImages(null) {
            @Override
            void prefetch(Collection<ReferenceCards.Card> wanted) {}

            @Override
            Mat read(ReferenceCards.Card card) {
                return pictures.get(card.key());
            }
        });
    }

    /** Adds a printing with its picture; its id is the set and number, padded to a real id's length. */
    private String printing(String set, String number, Mat picture) {
        return printing("bear", set, number, picture);
    }

    private String printing(String oracle, String set, String number, Mat picture) {
        String id = "%8s-0000-0000-0000-%12s".formatted(set, number).replace(' ', '0');
        jdbc.sql("""
                INSERT INTO scryfall_card (id, oracle_id, name, set_code, set_name, collector_number, digital, image_normal, image_back)
                VALUES (?, ?, 'Bear', ?, 'Set', ?, 0, 'front.jpg', 'back.jpg')""").params(id, oracle, set, number).update();
        pictures.put(id, picture);
        return id;
    }

    /** A card with grainy art, the same grain on every one (reprints share their art). */
    private static Mat card(String number, String set) {
        Mat m = CollectorLineTest.card(number, set);
        Mat art = m.submat(new Rect(30, 60, 428, 320)), grain = new Mat(art.size(), art.type());
        Core.setRNGSeed(7);
        Core.randn(grain, 0, 30);
        Core.add(art, grain, art);
        return m;
    }

    /** A star-like symbol over the lower right of the art, as on a promo pack card. */
    private static Mat stamp(Mat card) {
        Mat m = card.clone();
        for (int i = -16; i <= 16; i += 8) {
            Imgproc.line(m, new Point(420 + i, 330), new Point(420 - i / 2.0, 366), new Scalar(240, 240, 240), 2);
        }
        return m;
    }

    /** What the picture check hands over: these index ids scored alike, the first a little better. */
    private Result scored(String... keys) {
        var found = cards.find(List.of(keys));
        var list = Arrays.stream(keys).map(k -> new Candidate(found.get(k), 200, 0.5f, WHOLE_FRAME)).toList();
        return new Result(Verdict.SURE, list.getFirst(), list.subList(1, list.size()), List.of(), 10, 5);
    }

    private static List<String> open(Result r) {
        return r.openVersions().stream().map(ReferenceCards.Card::id).toList();
    }

    @Test
    void aCardWithoutAStampIsTheRegularOneEvenWhenOnlyThePromoWasFound() throws Exception {
        Mat card = card("U 0190", "MH3");
        String regular = printing("mh3", "190", card), promo = printing("pmh3", "190p", stamp(card));

        for (var scan : List.of(scored(promo), scored(promo, regular), scored(regular, promo))) {
            var r = picker.pick(scan, card);
            assertThat(r.best().card().id()).isEqualTo(regular);
            assertThat(open(r)).isEmpty();
        }
    }

    @Test
    void aStampedCardIsSuggestedAsThePromoButStillAsked() throws Exception {
        Mat card = card("U 0190", "MH3");
        String regular = printing("mh3", "190", card), promo = printing("pmh3", "190p", stamp(card));

        assertThat(open(picker.pick(scored(regular), stamp(card)))).containsExactly(promo, regular);
    }

    @Test
    void whenTheStampCantBeSeenTheRegularCardIsSuggestedAndAsked() throws Exception {
        Mat card = card("U 0190", "MH3");
        String regular = printing("mh3", "190", card), promo = printing("pmh3", "190p", stamp(card));
        Mat glare = card.clone();
        Mat washedOut = glare.submat(new Rect(380, 300, 80, 100));
        Core.setRNGSeed(8);
        Core.randn(washedOut, 230, 10);

        assertThat(open(picker.pick(scored(promo, regular), glare))).containsExactly(regular, promo);
        // the back of the card doesn't show the stamp either
        assertThat(open(picker.pick(scored(ReferenceCards.backKey(promo)), card))).containsExactly(regular, promo);
        // nor can it be judged without the promo's picture
        pictures.put(promo, null);
        assertThat(open(picker.pick(scored(promo, regular), card))).containsExactly(regular, promo);
    }

    @Test
    void theSmallPrintChoosesBetweenReprintsAndTheRestIsAsked() throws Exception {
        Mat mh3 = card("R 0459", "MH3"), other = card("U 0118", "SCD");
        String a = printing("scd", "118", other), b = printing("mh3", "459", mh3);

        var r = picker.pick(scored(a, b), mh3);
        assertThat(r.best().card().id()).isEqualTo(b);
        assertThat(open(r)).isEmpty();

        pictures.put(a, mh3); // two printings with the same small print
        assertThat(open(picker.pick(scored(a, b), mh3))).containsExactlyInAnyOrder(a, b);
    }

    @Test
    void knowsWhichPrintingsAreStampedCopies() {
        Mat card = card("U 0190", "MH3");
        String regular = printing("mh3", "190", card);
        String pack = printing("pmh3", "190p", card), date = printing("pmh3", "190s", card), numbered = printing("mh3", "190z", card);
        String alone = printing("pmh3", "7p", card), another = printing("ox", "pmh3", "191p", card);
        printing("mh3", "191", card);
        var c = cards.find(List.of(regular, pack, date, numbered, alone, another));

        for (String id : List.of(regular, pack, date, numbered)) assertThat(cards.regular(c.get(id)).id()).isEqualTo(regular);
        assertThat(cards.regular(c.get(alone)).id()).isEqualTo(alone);     // no regular card known
        assertThat(cards.regular(c.get(another)).id()).isEqualTo(another); // that number is a different card
        assertThat(cards.stamped(c.get(regular))).extracting(ReferenceCards.Card::id)
                .containsExactlyInAnyOrder(pack, date, numbered);
    }
}
