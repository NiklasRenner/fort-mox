package dk.renner.vault.collection;

import dk.renner.vault.catalog.CardSummary;
import dk.renner.vault.catalog.CatalogRepository;
import dk.renner.vault.prices.CurrentPrices;
import dk.renner.vault.prices.GapFiller;
import dk.renner.vault.prices.PricePoint;
import dk.renner.vault.prices.Valuation;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Read model for the collection: items grouped per printing+finish, valued at today's prices. */
@Service
public class CollectionService {
    private final CollectionRepository items;
    private final CatalogRepository catalog;
    private final CurrentPrices currentPrices;

    public CollectionService(CollectionRepository items, CatalogRepository catalog, CurrentPrices currentPrices) {
        this.items = items;
        this.catalog = catalog;
        this.currentPrices = currentPrices;
    }

    /**
     * One row per printing and finish.
     *
     * @param unitValueCents today's value of one copy in that finish (see prices.Valuation),
     *                       null if unknown
     * @param unitValuePrevCents the same about a month earlier
     * @param paidCents      total paid for the copies where the price is known
     * @param copies         the collection items behind this row, so clients can filter by purchase date or price paid
     */
    public record Entry(CardSummary card, boolean foil, int quantity, Long unitValueCents, Long valueCents,
                        long paidCents, int pricedQuantity, Long unitValuePrevCents, List<Long> itemIds,
                        List<Copy> copies) {}

    /**
     * One collection item: {@code acquiredOn} is the order date (yyyy-MM-dd) for cards that came from an order, or the
     * day you got it (the day of the scan for scanned ones); {@code addedAt} when it went into the collection (an instant).
     */
    public record Copy(long id, int quantity, Long unitPriceCents, String acquiredOn, String addedAt) {}

    /**
     * @param valueCents       today's value of every copy
     * @param paidCents        what was paid for the copies whose purchase price is known
     * @param pricedValueCents today's value of those same copies, so gain = pricedValueCents - paidCents is not
     *                         skewed by opened or traded cards that have no purchase price
     * @param valuePrevCents   value of every copy about a month earlier ({@code previousPriceDate})
     */
    public record Summary(int cards, int uniquePrintings, long valueCents, long paidCents, long pricedValueCents,
                          long valuePrevCents, String priceDate, String previousPriceDate) {}

    public List<Entry> entries() {
        List<CollectionRepository.Item> all = items.all();
        Map<Integer, CardSummary> cards = catalog.summaries(all.stream().map(CollectionRepository.Item::idProduct)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(CardSummary::idProduct, Function.identity()));

        record Key(int idProduct, boolean foil) {}
        Map<Key, List<CollectionRepository.Item>> groups = new LinkedHashMap<>();
        for (var i : all) groups.computeIfAbsent(new Key(i.idProduct(), i.foil()), k -> new ArrayList<>()).add(i);

        List<Entry> out = new ArrayList<>();
        groups.forEach((k, list) -> {
            CardSummary c = cards.get(k.idProduct());
            if (c == null) return;
            int qty = list.stream().mapToInt(CollectionRepository.Item::quantity).sum();
            long paid = 0;
            int pricedQty = 0;
            for (var i : list) {
                if (i.unitPriceCents() != null) {
                    paid += i.unitPriceCents() * i.quantity();
                    pricedQty += i.quantity();
                }
            }
            Long unit = Valuation.copyValue(c.value(), c.valueFoil(), k.foil());
            Long prev = Valuation.copyValue(c.valuePrev(), c.valueFoilPrev(), k.foil());
            out.add(new Entry(c, k.foil(), qty, unit, unit == null ? null : unit * qty, paid, pricedQty, prev,
                    list.stream().map(CollectionRepository.Item::id).toList(),
                    list.stream().map(i -> new Copy(i.id(), i.quantity(), i.unitPriceCents(), i.acquiredOn(), i.addedAt())).toList()));
        });
        out.sort(Comparator.comparing((Entry e) -> e.valueCents() == null ? 0 : e.valueCents()).reversed());
        return out;
    }

    public Summary summary() {
        var entries = entries();
        var dates = currentPrices.dates();
        long value = 0, paid = 0, pricedValue = 0, prev = 0;
        int cards = 0;
        for (var e : entries) {
            cards += e.quantity();
            if (e.valueCents() != null) {
                value += e.valueCents();
                // gain only counts copies with both a purchase price and a value today
                paid += e.paidCents();
                pricedValue += e.unitValueCents() * e.pricedQuantity();
            }
            if (e.unitValuePrevCents() != null) prev += e.unitValuePrevCents() * e.quantity();
            else if (e.valueCents() != null) prev += e.valueCents();
        }
        return new Summary(cards, entries.size(), value, paid, pricedValue, prev, dates.latest(), dates.previous());
    }

    /** Collection value per day; days without a price guide are interpolated (estimated = true). */
    public record ValueDay(String date, Long valueCents, boolean estimated) {}

    public List<ValueDay> valueHistory() {
        List<PricePoint> known = items.valueHistory().stream()
                .map(v -> new PricePoint(LocalDate.parse(v.date()), new Long[]{v.valueCents()}, false)).toList();
        return GapFiller.fill(known).stream()
                .map(p -> new ValueDay(p.date().toString(), p.values()[0], p.estimated())).toList();
    }
}
