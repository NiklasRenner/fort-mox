package dk.renner.vault.decks;

import dk.renner.vault.decks.DeckText.Board;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

class DeckTextTest {

    static String moxfieldExport() throws IOException {
        try (var in = DeckTextTest.class.getResourceAsStream("/fixtures/decks/moxfield-caesar.txt")) {
            return new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsAMoxfieldExport() throws IOException {
        var parsed = DeckText.parse(moxfieldExport());
        assertThat(parsed.problems()).isEmpty();
        assertThat(parsed.hasCommanderHeading()).isFalse();

        var main = parsed.lines().stream().filter(l -> l.board() == null).toList();
        var side = parsed.lines().stream().filter(l -> l.board() == Board.MAYBE).toList();
        // the export as pasted has 96 cards (91 lines)
        assertThat(main.stream().mapToInt(DeckText.Line::quantity).sum()).isEqualTo(96);
        assertThat(side).hasSize(27);

        var caesar = main.getFirst();
        assertThat(caesar.name()).isEqualTo("Caesar, Legion's Emperor");
        assertThat(caesar.setCode()).isEqualTo("pip");
        assertThat(caesar.collectorNumber()).isEqualTo("529");
        assertThat(caesar.finish()).isEqualTo("foil");

        assertThat(find(parsed, "Demonic Tutor").finish()).isEqualTo("etched");
        assertThat(find(parsed, "Mountain").quantity()).isEqualTo(3);
        assertThat(find(parsed, "City on Fire").collectorNumber()).isEqualTo("135s");
        assertThat(find(parsed, "Reliquary Tower").setCode()).isEqualTo("plg20");
        assertThat(find(parsed, "The Golden Throne").setCode()).isEqualTo("40k");
        // Moxfield writes double-faced cards with one slash; Scryfall's name has two
        assertThat(find(parsed, "Dollmaker's Shop // Porcelain Gallery").finish()).isEqualTo("nonfoil");
        assertThat(find(parsed, "Ajani, Nacatl Pariah // Ajani, Nacatl Avenger").board()).isEqualTo(Board.MAYBE);
    }

    @Test
    void readsOtherCommonFormats() {
        var parsed = DeckText.parse("""
                About
                Name My Deck

                Commander
                1 Atraxa, Praetors' Voice

                Deck
                1x Sol Ring
                Arcane Signet
                4 Forest (M21) 274 #Lands #!Basics
                // a comment
                1 Erase (Not the Urza's Legacy One)

                Maybeboard:
                2 Llanowar Elves (DOM) 168 *F*
                0 Sol Ring
                """);
        assertThat(parsed.hasCommanderHeading()).isTrue();
        assertThat(parsed.lines()).extracting(DeckText.Line::name).containsExactly(
                "Atraxa, Praetors' Voice", "Sol Ring", "Arcane Signet", "Forest", "Erase (Not the Urza's Legacy One)",
                "Llanowar Elves");
        assertThat(parsed.lines()).extracting(DeckText.Line::board).containsExactly(
                Board.COMMANDER, Board.MAIN, Board.MAIN, Board.MAIN, Board.MAIN, Board.MAYBE);
        assertThat(parsed.lines().get(3).quantity()).isEqualTo(4);
        assertThat(parsed.lines().get(3).collectorNumber()).isEqualTo("274");
        assertThat(parsed.lines().get(5).finish()).isEqualTo("foil");
        assertThat(parsed.problems()).extracting(DeckText.Problem::raw).containsExactly("0 Sol Ring");
    }

    @Test
    void writesMoxfieldsFormatAndReadsItBack() {
        var cards = List.of(
                new DeckText.Entry(Board.MAIN, 3, "Mountain", "pip", "323", "nonfoil"),
                new DeckText.Entry(Board.MAYBE, 1, "Grave Pact", "cmd", "85", "nonfoil"),
                new DeckText.Entry(Board.MAIN, 1, "Dollmaker's Shop // Porcelain Gallery", "dsk", "4", "nonfoil"),
                new DeckText.Entry(Board.COMMANDER, 1, "Caesar, Legion's Emperor", "pip", "529", "foil"),
                new DeckText.Entry(Board.MAIN, 1, "Demonic Tutor", "sta", "90", "etched"));
        String text = DeckText.format(cards);
        assertThat(text).isEqualTo("""
                1 Caesar, Legion's Emperor (PIP) 529 *F*
                1 Demonic Tutor (STA) 90 *E*
                1 Dollmaker's Shop / Porcelain Gallery (DSK) 4
                3 Mountain (PIP) 323

                SIDEBOARD:
                1 Grave Pact (CMD) 85
                """);
        var back = DeckText.parse(text);
        assertThat(back.problems()).isEmpty();
        assertThat(back.lines()).hasSize(5);
        assertThat(back.lines().get(2).name()).isEqualTo("Dollmaker's Shop // Porcelain Gallery");
    }

    private static DeckText.Line find(DeckText.Parsed p, String name) {
        return p.lines().stream().filter(l -> l.name().equals(name)).findFirst().orElseThrow();
    }
}
