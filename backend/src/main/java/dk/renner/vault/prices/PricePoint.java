package dk.renner.vault.prices;

import java.time.LocalDate;

/**
 * Prices for one product on one day, in euro cents.
 * {@code values} follows {@link PriceField} order. {@code estimated} is true when the day was missing
 * and the values were interpolated by {@link GapFiller}.
 */
public record PricePoint(LocalDate date, Long[] values, boolean estimated) {
    public Long get(PriceField f) {
        return values[f.ordinal()];
    }
}
