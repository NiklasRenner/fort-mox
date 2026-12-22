package dk.renner.vault.web;

import dk.renner.vault.decks.DeckImporter;
import dk.renner.vault.decks.DeckService;
import dk.renner.vault.decks.Printings;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Supplier;

/** Decks: list, build, import from / export to Moxfield text. Bad input answers 400 with a message for the user. */
@RestController
@RequestMapping("/api/decks")
public class DeckController {
    private final DeckService decks;
    private final DeckImporter importer;

    public DeckController(DeckService decks, DeckImporter importer) {
        this.decks = decks;
        this.importer = importer;
    }

    @GetMapping
    public List<DeckService.DeckView> all() {
        return decks.all();
    }

    @GetMapping("/{id}")
    public DeckService.DeckView deck(@PathVariable long id) {
        return decks.find(id).orElseThrow(DeckController::notFound);
    }

    public record DeckRequest(String name, String format, String description) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> create(@RequestBody DeckRequest r) {
        return Map.of("id", run(() -> decks.create(r.name(), r.format(), r.description())));
    }

    @PutMapping("/{id}")
    public void update(@PathVariable long id, @RequestBody DeckRequest r) {
        if (!run(() -> decks.update(id, r.name(), r.format(), r.description()))) throw notFound();
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        if (!decks.delete(id)) throw notFound();
    }

    // ----- import / export -----

    public record ImportRequest(String name, String format, String text) {}

    /** A new deck from pasted text. */
    @PostMapping("/import")
    public DeckImporter.Report importNew(@RequestBody ImportRequest r) {
        return run(() -> importer.importNew(r.name(), r.format(), r.text()));
    }

    public record ImportIntoRequest(String text, Boolean replace) {}

    /** Pasted text into this deck; {@code replace} empties the deck first. */
    @PostMapping("/{id}/import")
    public DeckImporter.Report importInto(@PathVariable long id, @RequestBody ImportIntoRequest r) {
        return run(() -> importer.importInto(id, r.text(), Boolean.TRUE.equals(r.replace())));
    }

    /** The deck as text in Moxfield's format (paste it into Moxfield's import box). */
    @GetMapping(value = "/{id}/export", produces = MediaType.TEXT_PLAIN_VALUE)
    public String export(@PathVariable long id) {
        return run(() -> decks.export(id));
    }

    // ----- cards -----

    @PostMapping("/{id}/cards")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> add(@PathVariable long id, @RequestBody DeckService.NewCard c) {
        return Map.of("id", run(() -> decks.addCard(id, c)));
    }

    @PatchMapping("/{id}/cards/{cardId}")
    public void change(@PathVariable long id, @PathVariable long cardId, @RequestBody DeckService.CardChange c) {
        run(() -> {
            decks.changeCard(id, cardId, c);
            return null;
        });
    }

    @DeleteMapping("/{id}/cards/{cardId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable long id, @PathVariable long cardId) {
        run(() -> {
            decks.removeCard(id, cardId);
            return null;
        });
    }

    /** Every paper printing of a card, for "change printing". */
    @GetMapping("/printings/{oracleId}")
    public List<Printings.Printing> printings(@PathVariable String oracleId) {
        return decks.printingsOf(oracleId);
    }

    private static <T> T run(Supplier<T> action) {
        try {
            return action.get();
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such deck");
    }
}
