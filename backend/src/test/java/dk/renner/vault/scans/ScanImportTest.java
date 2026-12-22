package dk.renner.vault.scans;

import dk.renner.vault.AppTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Scanned cards → collection: which listing a printing + finish becomes, what's already owned, add and skip. */
class ScanImportTest extends AppTest {    @Autowired ScanImport toAdd;

    void product(int id, String scryfallId, String printingId, String finish) {
        jdbc.sql("INSERT INTO product (id_product, name, match_type, is_mtg, scryfall_id, printing_id, finish) VALUES (?,?,?,?,?,?,?)")
                .params(id, "Card " + id, "EXACT", 1, scryfallId, printingId, finish).update();
    }

    long scan(String printingId, String finish) {
        long id = jdbc.sql("SELECT COALESCE(MAX(id), 0) + 1 FROM scan_photo").query(Long.class).single();
        jdbc.sql("""
                INSERT INTO scan_photo (id, file, sha256, content_type, bytes, taken_at, printing_id, finish, source)
                VALUES (?,?,?,?,?,?,?,?,'live')""")
                .params(id, "f" + id + ".jpg", "sha" + id, "image/jpeg", 1, "2026-12-18T00:00:00Z", printingId, finish).update();
        toAdd.enlist(id);
        toAdd.enlist(id); // twice is still once
        return id;
    }

    int copies(int idProduct, boolean foil) {
        return jdbc.sql("SELECT COALESCE(SUM(quantity), 0) FROM collection_item WHERE id_product = ? AND foil = ?")
                .params(idProduct, foil ? 1 : 0).query(Integer.class).single();
    }

    @Test
    void theListingThatIsThePrintingWinsOverOneThatBorrowsItsArt() {
        // Great Furnace, The List MRD-282: 695310 is that printing; 687572 (lower id) is a foil-only Secret Lair copy
        // that only borrows its art. The deck page showed the Secret Lair copy for both finishes.
        product(687572, "gf", null, null);
        product(695310, "gf", "gf", null);
        jdbc.sql("INSERT INTO price_evidence (id_product, has_nonfoil, has_foil) VALUES (687572, 0, 1), (695310, 1, 1)").update();

        assertThat(toAdd.listingFor("gf", "nonfoil")).isEqualTo(695310);
        assertThat(toAdd.listingFor("gf", "foil")).isEqualTo(695310);
    }

    @Test
    void aListingPricedInTheFinishWinsAmongArtBorrowers() {
        product(810, "bw", null, null);  // only ever priced in foil
        product(811, "bw", null, null);
        jdbc.sql("INSERT INTO price_evidence (id_product, has_nonfoil, has_foil) VALUES (810, 0, 1), (811, 1, 0)").update();

        assertThat(toAdd.listingFor("bw", "nonfoil")).isEqualTo(811);
        assertThat(toAdd.listingFor("bw", "foil")).isEqualTo(810);
    }

    @Test
    void scannedCardsGoIntoTheCollectionAsTheirListing() {
        product(100, "p1", null, null);          // the printing's listing: every finish
        product(101, null, "p1", "etched");      // Cardmarket sells its etched version separately
        product(200, "p2", null, null);
        jdbc.sql("""
                INSERT INTO collection_item (id_product, quantity, foil, condition, acquired_on, added_at)
                VALUES (100, 2, 0, 'NM', '2026-01-01', '2026-01-01')""").update();

        long owned = scan("p1", "nonfoil"), etched = scan("p1", "etched"), noFinish = scan("p2", null),
                unsold = scan("p9", "foil"), unknown = scan(null, null), dropped = scan("p2", "foil");

        var list = toAdd.list();
        assertThat(list).extracting(e -> e.photo().id()).containsExactly(owned, etched, noFinish, unsold, unknown, dropped);
        var first = list.getFirst();
        assertThat(first.idProduct()).isEqualTo(100);
        assertThat(first.owned()).isEqualTo(2);             // already have two: the user is asked
        assertThat(list.get(1).idProduct()).isEqualTo(101);  // the etched listing
        assertThat(list.get(1).owned()).isZero();            // owning the non-foil doesn't make an etched a duplicate
        assertThat(list.get(2).problem()).isNull();           // no finish picked: added as normal
        assertThat(list.get(2).finish()).isEqualTo("nonfoil");
        assertThat(list.get(3).problem()).contains("Not sold on Cardmarket");
        assertThat(list.get(4).problem()).isEqualTo("Pick the card");

        assertThatThrownBy(() -> toAdd.accept(List.of(owned), List.of(owned), List.of(), null)).isInstanceOf(IllegalArgumentException.class);

        var outcome = toAdd.accept(List.of(owned, etched, noFinish), List.of(dropped), List.of(), null);
        assertThat(outcome.added()).isEqualTo(3);
        assertThat(outcome.skipped()).isEqualTo(1);
        assertThat(outcome.notAdded()).isEmpty();
        assertThat(copies(100, false)).isEqualTo(3);
        assertThat(copies(101, true)).isEqualTo(1);
        assertThat(copies(200, false)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT DISTINCT condition || ' ' || acquired_on FROM collection_item WHERE note = 'Scanned'")
                .query(String.class).list()).containsExactly("EX " + java.time.LocalDate.now());
        assertThat(toAdd.list()).extracting(e -> e.photo().id()).containsExactly(unsold, unknown);

        // added once only: accepting the same scan again does nothing
        assertThat(toAdd.accept(List.of(owned), List.of(), List.of(), null).notAdded()).containsExactly(owned);
        assertThat(copies(100, false)).isEqualTo(3);
    }

    void printing(String id, String name) {
        jdbc.sql("INSERT INTO scryfall_card (id, oracle_id, name, set_code, set_name, collector_number, finishes) VALUES (?,?,?,?,?,?,?)")
                .params(id, "o-" + id, name, "tst", "Test Set", id, "nonfoil,foil").update();
    }

    @Test
    void scansCanAlsoBecomeADeck() {
        printing("d1", "Commander Card");
        printing("d2", "Owned Card");
        printing("d3", "New Card");
        product(301, "d1", null, null);
        product(302, "d2", null, null);
        product(303, "d3", null, null);
        jdbc.sql("INSERT INTO collection_item (id_product, quantity, foil, condition, acquired_on, added_at) VALUES (302, 1, 0, 'NM', '2026-01-01', '2026-01-01')").update();
        long commander = scan("d1", null), owned = scan("d2", "nonfoil"), fresh = scan("d3", "foil"), again = scan("d3", "foil");

        // the owned card is skipped for the collection but is still in the deck
        var out = toAdd.accept(List.of(commander, fresh, again), List.of(owned), List.of(),
                new ScanImport.DeckTarget(null, "Scanned deck", null, List.of(commander)));
        assertThat(out.added()).isEqualTo(3);
        assertThat(out.deckId()).isNotNull();
        assertThat(out.deckCards()).isEqualTo(4);
        var rows = jdbc.sql("SELECT board || ' ' || scryfall_id || ' ' || finish || ' ' || quantity FROM deck_card WHERE deck_id = ? ORDER BY board, scryfall_id")
                .param(out.deckId()).query(String.class).list();
        assertThat(rows).containsExactly("commander d1 nonfoil 1", "main d2 nonfoil 1", "main d3 foil 2");
        assertThat(jdbc.sql("SELECT name FROM deck WHERE id = ?").param(out.deckId()).query(String.class).single())
                .isEqualTo("Scanned deck");

        // into an existing deck
        long more = scan("d2", "nonfoil");
        var second = toAdd.accept(List.of(), List.of(more), List.of(), new ScanImport.DeckTarget(out.deckId(), null, null, null));
        assertThat(second.deckId()).isEqualTo(out.deckId());
        assertThat(jdbc.sql("SELECT quantity FROM deck_card WHERE deck_id = ? AND scryfall_id = 'd2'").param(out.deckId())
                .query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void repeatsLeaveTheListAndStayOutOfTheDeck() {
        jdbc.sql("""
                INSERT INTO scryfall_card (id, oracle_id, name, set_code, set_name, collector_number, finishes, type_line)
                VALUES ('r1', 'o-r1', 'Leader', 'tst', 'Test Set', 'r1', 'nonfoil,foil', 'Legendary Creature — Elf'),
                       ('r2', 'o-r2', 'Forest', 'tst', 'Test Set', 'r2', 'nonfoil,foil', 'Basic Land — Forest')""").update();
        product(401, "r1", null, null);
        product(402, "r2", null, null);
        long leader = scan("r1", null), twice = scan("r1", null), forest = scan("r2", null);

        var mine = List.of(leader, twice, forest);
        var list = toAdd.list().stream().filter(e -> mine.contains(e.photo().id())).toList();
        assertThat(list).extracting(ScanImport.Entry::canBeCommander).containsExactly(true, true, false);
        assertThat(list).extracting(ScanImport.Entry::anyNumber).containsExactly(false, false, true);

        assertThatThrownBy(() -> toAdd.accept(List.of(leader), List.of(), List.of(leader), null))
                .isInstanceOf(IllegalArgumentException.class);
        var out = toAdd.accept(List.of(leader, forest), List.of(), List.of(twice),
                new ScanImport.DeckTarget(null, "Elves", "modern", List.of(leader)));
        assertThat(out.added()).isEqualTo(2);
        assertThat(out.skipped()).isEqualTo(1);
        assertThat(out.deckCards()).isEqualTo(2);
        assertThat(toAdd.list()).extracting(e -> e.photo().id()).doesNotContain(twice);
        assertThat(jdbc.sql("SELECT format FROM deck WHERE id = ?").param(out.deckId()).query(String.class).single())
                .isEqualTo("modern");
    }
}
