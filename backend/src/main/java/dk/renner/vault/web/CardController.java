package dk.renner.vault.web;

import dk.renner.vault.catalog.CardSummary;
import dk.renner.vault.catalog.CatalogRepository;
import dk.renner.vault.catalog.ScryfallTags;
import dk.renner.vault.catalog.SearchQuery;
import dk.renner.vault.collection.CollectionRepository;
import dk.renner.vault.orders.OrderRepository;
import dk.renner.vault.prices.Era;
import dk.renner.vault.prices.MarketMovers;
import dk.renner.vault.prices.PriceField;
import dk.renner.vault.prices.PriceHistoryService;
import dk.renner.vault.prices.PricePoint;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class CardController {
    private final CatalogRepository catalog;
    private final PriceHistoryService history;
    private final MarketMovers movers;
    private final OrderRepository orders;
    private final CollectionRepository collection;
    private final ScryfallTags tags;

    public CardController(CatalogRepository catalog, PriceHistoryService history, MarketMovers movers,
                          OrderRepository orders, CollectionRepository collection, ScryfallTags tags) {
        this.catalog = catalog;
        this.history = history;
        this.movers = movers;
        this.orders = orders;
        this.collection = collection;
        this.tags = tags;
    }

    /**
     * Card search: one page of cards and how many the search finds in all (cards, or printings unless
     * {@code unique}). {@code q} is the search box's query language (see CardQuery), which carries every filter; a
     * query it can't read answers 400 with a message for the user.
     */
    @GetMapping("/cards/search")
    public ResponseEntity<?> search(@RequestParam(defaultValue = "") String q,
                                    @RequestParam(defaultValue = "true") boolean unique,
                                    @RequestParam(defaultValue = "NAME") SearchQuery.Sort sort,
                                    @RequestParam(defaultValue = "60") int limit,
                                    @RequestParam(defaultValue = "0") int offset) {
        return answer(() -> catalog.search(new SearchQuery(q, unique, sort, Math.min(limit, 200), Math.max(offset, 0))));
    }

    /**
     * The Cardmarket listings in your collection that match {@code q}, for the Cards page's "Owned" view: it lists
     * collection rows (printing + finish, with paid and gain) and keeps those whose product is in this list.
     */
    @GetMapping("/cards/owned-matches")
    public ResponseEntity<?> ownedMatches(@RequestParam(defaultValue = "") String q) {
        return answer(() -> catalog.ownedMatches(q));
    }

    /** A query the search box's language can't read answers 400 with a message for the user. */
    private static ResponseEntity<?> answer(Supplier<Object> search) {
        try {
            return ResponseEntity.ok(search.get());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    /**
     * {@code listings}: every Cardmarket listing of this card's printing, itself included (one, unless split by finish).
     * {@code tags}: what the card does (removal, ramp ...), see ScryfallTags.
     * {@code ownedPrintings}: copies you own of each printing of the card, see CollectionRepository.ownedByPrinting.
     */
    public record CardDetail(CardSummary card, Map<String, Object> details, List<CardSummary> listings,
                             List<CardSummary> printings, List<OrderRepository.LineView> purchases,
                             List<CollectionRepository.Item> owned, List<String> tags, Map<String, Integer> ownedPrintings) {}

    /** The otag: labels, with how many cards have each (0 until the first download). */
    @GetMapping("/cards/tags")
    public List<Map<String, Object>> tags() {
        return tags.counts();
    }

    @GetMapping("/cards/{idProduct}")
    public CardDetail card(@PathVariable int idProduct) {
        CardSummary card = catalog.summary(idProduct)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown product " + idProduct));
        Map<String, Object> details = catalog.scryfallIdFor(idProduct).flatMap(catalog::scryfallDetails).orElse(Map.of());
        List<CardSummary> printings = catalog.printings(card.oracleId());
        if (printings.isEmpty()) printings = List.of(card);
        List<CardSummary> listings = catalog.listings(card.printingId());
        if (listings.isEmpty()) listings = List.of(card);
        return new CardDetail(card, details, listings, printings, orders.linesForProduct(idProduct), collection.itemsForProduct(idProduct),
                tags.tagsOf(card.oracleId()), collection.ownedByPrinting(card.oracleId()));
    }

    /** Daily prices in euro cents, oldest first. Missing days are interpolated (estimated = true) unless fill=false. */
    @GetMapping("/cards/{idProduct}/history")
    public List<Map<String, Object>> history(@PathVariable int idProduct,
                                             @RequestParam(defaultValue = "0") int days,
                                             @RequestParam(defaultValue = "true") boolean fill) {
        return history.history(idProduct, days, fill).stream().map(CardController::toJson).toList();
    }

    static Map<String, Object> toJson(PricePoint p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("date", p.date().toString());
        m.put("estimated", p.estimated());
        for (PriceField f : PriceField.values()) m.put(camel(f), p.get(f));
        return m;
    }

    private static String camel(PriceField f) {
        String[] parts = f.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) sb.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
        return sb.toString();
    }

    public record Mover(CardSummary card, boolean foil, long fromCents, long toCents, double changePct) {}

    public record MoversView(String from, String to, List<Mover> risers, List<Mover> fallers) {}

    /** Biggest value changes over the last week (see MarketMovers); hidden products are left out. */
    @GetMapping("/market/movers")
    public MoversView movers(@RequestParam(defaultValue = "100") long minCents,
                             @RequestParam(defaultValue = "ALL") Era era,
                             @RequestParam(defaultValue = "false") boolean foil,
                             @RequestParam(defaultValue = "24") int limit) {
        var result = movers.movers(minCents, era, foil, limit);
        Set<Integer> ids = new HashSet<>();
        result.risers().forEach(m -> ids.add(m.idProduct()));
        result.fallers().forEach(m -> ids.add(m.idProduct()));
        Map<Integer, CardSummary> cards = catalog.summaries(ids).stream()
                .collect(Collectors.toMap(CardSummary::idProduct, Function.identity()));
        Function<List<MarketMovers.Move>, List<Mover>> view = moves -> moves.stream()
                .filter(m -> cards.containsKey(m.idProduct()))
                .map(m -> new Mover(cards.get(m.idProduct()), m.foil(), m.fromCents(), m.toCents(), m.changePct()))
                .toList();
        return new MoversView(result.dates().previous(), result.dates().latest(), view.apply(result.risers()),
                view.apply(result.fallers()));
    }
}
