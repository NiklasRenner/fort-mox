package dk.renner.vault.prices;

import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * Which price guides a change is measured between: the latest one and the one a {@link Window} earlier. Every
 * "change" in the app (collection box, card tiles, market movers) gets its dates here.
 */
@Component
public class PriceDates {
    /** How far back a change looks. */
    public enum Window {
        /** "Recent change": the collection's change box, the change chip on card tiles (current_price *_prev). */
        RECENT(30),
        /** Market movers: short, so recent spikes stand out. */
        MOVERS(7);

        public final int days;

        Window(int days) {
            this.days = days;
        }
    }

    /** The latest price guide date and the one compared with ("" for both when there are none). */
    public record Dates(String latest, String previous) {
        /** Fewer than two guides on different days: there is no change to show. */
        public boolean empty() {
            return latest.isEmpty() || latest.equals(previous);
        }
    }

    private final PriceRepository prices;

    public PriceDates(PriceRepository prices) {
        this.prices = prices;
    }

    /** The latest guide and the one {@code window} before it; with less history, the oldest guide we have. */
    public Dates compare(Window window) {
        var latest = prices.latestDate();
        if (latest.isEmpty()) return new Dates("", "");
        String previous = prices.dateOnOrBefore(latest.get().minusDays(window.days))
                .map(LocalDate::toString)
                .orElseGet(() -> prices.stats().first());
        return new Dates(latest.get().toString(), previous);
    }
}
