package dk.renner.vault.web;

import dk.renner.vault.collection.CollectionRepository;
import dk.renner.vault.collection.CollectionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/collection")
public class CollectionController {
    private final CollectionService service;
    private final CollectionRepository items;

    public CollectionController(CollectionService service, CollectionRepository items) {
        this.service = service;
        this.items = items;
    }

    @GetMapping
    public List<CollectionService.Entry> entries() {
        return service.entries();
    }

    @GetMapping("/summary")
    public CollectionService.Summary summary() {
        return service.summary();
    }

    /** Collection value per day; days without a price guide are interpolated (estimated = true). */
    @GetMapping("/value-history")
    public List<CollectionService.ValueDay> valueHistory() {
        return service.valueHistory();
    }

    // ----- add from orders -----

    public record PendingView(int lines, int cards, List<CollectionRepository.PendingLine> preview) {}

    /** Order lines not yet added to (or declined for) the collection. No sourceFileIds = all files. */
    @GetMapping("/pending")
    public PendingView pending(@RequestParam(required = false) List<Long> sourceFileIds) {
        var lines = items.pending(sourceFileIds == null ? List.of() : sourceFileIds);
        int cards = lines.stream().mapToInt(CollectionRepository.PendingLine::quantity).sum();
        return new PendingView(lines.size(), cards, lines.stream().limit(60).toList());
    }

    public record Decision(List<Long> sourceFileIds) {
        List<Long> ids() {
            return sourceFileIds == null ? List.of() : sourceFileIds;
        }
    }

    @PostMapping("/pending/accept")
    public Map<String, Integer> accept(@RequestBody(required = false) Decision d) {
        return Map.of("added", items.acceptPending(d == null ? List.of() : d.ids()));
    }

    @PostMapping("/pending/decline")
    public Map<String, Integer> decline(@RequestBody(required = false) Decision d) {
        return Map.of("declined", items.declinePending(d == null ? List.of() : d.ids()));
    }

    // ----- manual edits -----

    public record AddRequest(int idProduct, @Min(1) int quantity, boolean foil, String condition, String language,
                             Long unitPriceCents, String acquiredOn, String note) {}

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> add(@Valid @RequestBody AddRequest r) {
        long id = items.insert(new CollectionRepository.NewItem(r.idProduct(), r.quantity(), r.foil(), r.condition(),
                r.language(), r.unitPriceCents(), r.acquiredOn() == null ? LocalDate.now().toString() : r.acquiredOn(),
                r.note()));
        return Map.of("id", id);
    }

    public record UpdateRequest(@Min(1) int quantity, String condition, String note) {}

    @PutMapping("/items/{id}")
    public void update(@PathVariable long id, @Valid @RequestBody UpdateRequest r) {
        if (items.update(id, r.quantity(), r.condition(), r.note()) == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @DeleteMapping("/items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        if (items.delete(id) == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
