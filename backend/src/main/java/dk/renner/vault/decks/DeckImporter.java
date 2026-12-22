package dk.renner.vault.decks;

import dk.renner.vault.catalog.CardQuery;
import dk.renner.vault.decks.DeckText.Board;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * Pastes a deck list (Moxfield's export, or any "1 Card Name (SET) 123" text) into a deck. Each line is looked up by
 * set + collector number (the exact printing), else by name (see Printings.byName). Lines that can't be read or found
 * are reported, never guessed at silently.
 */
@Service
public class DeckImporter {
    private final DeckRepository decks;
    private final Printings printings;

    public DeckImporter(DeckRepository decks, Printings printings) {
        this.decks = decks;
        this.printings = printings;
    }

    /**
     * @param cards    copies added
     * @param problems lines left out, with why
     * @param notes    lines added, but not quite as written (another printing, a guessed commander)
     */
    public record Report(long deckId, int cards, List<DeckText.Problem> problems, List<DeckText.Problem> notes) {}

    /** A new deck from the text. */
    @Transactional
    public Report importNew(String name, String format, String text) {
        long id = decks.create(DeckService.cleanName(name), DeckService.cleanFormat(format), null);
        return fill(id, DeckService.cleanFormat(format), text);
    }

    /** Puts the text into an existing deck; {@code replace} empties it first (re-import after editing it elsewhere). */
    @Transactional
    public Report importInto(long deckId, String text, boolean replace) {
        var deck = decks.find(deckId).orElseThrow(() -> new NoSuchElementException("No such deck"));
        if (replace) decks.clear(deckId);
        Report r = fill(deckId, deck.format(), text);
        decks.touch(deckId);
        return r;
    }

    private record Resolved(DeckText.Line line, Printings.Printing printing) {}

    private Report fill(long deckId, String format, String text) {
        DeckText.Parsed parsed = DeckText.parse(text);
        List<DeckText.Problem> problems = new ArrayList<>(parsed.problems());
        List<DeckText.Problem> notes = new ArrayList<>();
        List<Resolved> resolved = new ArrayList<>();
        for (DeckText.Line l : parsed.lines()) {
            Optional<Printings.Printing> p = Optional.empty();
            if (l.setCode() != null && l.collectorNumber() != null) {
                p = printings.bySetAndNumber(l.setCode(), l.collectorNumber())
                        .filter(found -> sameCard(found.name(), l.name()));
            }
            if (p.isEmpty()) {
                p = printings.byName(l.name(), l.setCode());
                if (p.isPresent() && l.setCode() != null) {
                    notes.add(new DeckText.Problem(l.lineNo(), l.raw(), "Printing " + l.setCode().toUpperCase(Locale.ROOT)
                            + (l.collectorNumber() == null ? "" : " " + l.collectorNumber()) + " not found, used "
                            + p.get().setCode().toUpperCase(Locale.ROOT) + " " + p.get().collectorNumber()));
                }
            }
            if (p.isEmpty()) {
                problems.add(new DeckText.Problem(l.lineNo(), l.raw(), "No card called \"" + l.name() + "\""));
                continue;
            }
            resolved.add(new Resolved(l, p.get()));
        }

        int commanders = CardQuery.COMMANDER_FORMATS.contains(format) && !parsed.hasCommanderHeading()
                ? guessCommanders(resolved) : 0;
        int cards = 0;
        for (int i = 0; i < resolved.size(); i++) {
            var r = resolved.get(i);
            Board board = i < commanders ? Board.COMMANDER : r.line().board() == null ? Board.MAIN : r.line().board();
            if (i < commanders) notes.add(new DeckText.Problem(r.line().lineNo(), r.line().raw(),
                    "Listed first, so taken as the commander"));
            decks.add(deckId, board.key(), r.printing().id(), r.line().finish(), r.line().quantity());
            cards += r.line().quantity();
        }
        return new Report(deckId, cards, problems, notes);
    }

    /**
     * Moxfield's plain export has no "Commander" heading: it lists the commander(s) first, then the rest by name.
     * The first card is the commander when it can be one and either the deck has 100 cards or the second line breaks
     * the alphabetical order. Two partners: both first lines can be commanders and the order breaks after them.
     */
    static int guessCommanders(List<Resolved> lines) {
        List<Resolved> main = lines.stream().filter(r -> r.line().board() == null).toList();
        if (main.size() < 2 || main.get(0) != lines.get(0)) return 0;
        int total = main.stream().mapToInt(r -> r.line().quantity()).sum();
        var a = main.get(0).printing();
        var b = main.get(1).printing();
        if (!a.canBeCommander()) return 0;
        if (main.size() >= 3 && b.canBeCommander() && compare(a, b) <= 0 && compare(b, main.get(2).printing()) > 0) return 2;
        return total == DeckService.COMMANDER_DECK_SIZE || compare(a, b) > 0 ? 1 : 0;
    }

    private static int compare(Printings.Printing a, Printings.Printing b) {
        return a.name().compareToIgnoreCase(b.name());
    }

    /** The printing at that set + number must be the card the line names (or its front face). */
    static boolean sameCard(String printingName, String lineName) {
        String p = printingName.toLowerCase(Locale.ROOT), l = lineName.toLowerCase(Locale.ROOT);
        return p.equals(l) || p.startsWith(l + " // ") || l.startsWith(p + " // ") || p.split(" // ")[0].equals(l.split(" // ")[0]);
    }
}
