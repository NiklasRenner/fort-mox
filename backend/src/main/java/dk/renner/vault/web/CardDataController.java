package dk.renner.vault.web;

import dk.renner.vault.catalog.CardLinks;
import dk.renner.vault.catalog.CardSummary;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** How Cardmarket products are tied to Scryfall printings, and your corrections. */
@RestController
@RequestMapping("/api")
public class CardDataController {
    private final CardLinks links;

    public CardDataController(CardLinks links) {
        this.links = links;
    }

    @GetMapping("/card-data")
    public Map<String, Object> overview() {
        return links.overview();
    }

    /** Products of an expansion; without {@code expansion}: your owned cards that aren't linked exactly. */
    @GetMapping("/card-data/products")
    public List<CardSummary> products(@RequestParam(required = false) Integer expansion,
                                      @RequestParam(defaultValue = "true") boolean uncertain) {
        return links.products(expansion, uncertain);
    }

    @GetMapping("/cards/{id}/candidates")
    public List<CardLinks.Candidate> candidates(@PathVariable int id) {
        return links.candidates(id);
    }

    public record LinkRequest(String scryfallId, String note) {}

    @PutMapping("/cards/{id}/link")
    public ResponseEntity<Void> pin(@PathVariable int id, @RequestBody LinkRequest req) {
        links.override(id, req.scryfallId(), req.note());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/cards/{id}/link")
    public ResponseEntity<Void> unpin(@PathVariable int id) {
        links.override(id, null, null);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> bad(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", e.getMessage()));
    }
}
