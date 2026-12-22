package dk.renner.vault.prices;

/**
 * What a copy of a card is worth. The value of each finish (the higher of trend and low, but a low over 10x the trend is ignored; none without a trend) is
 * defined once, in SQL: the {@code value} / {@code value_foil} columns of the {@code product_price} view
 * (V18__value_in_product_price.sql, outlier rule V26__ignore_outlier_low.sql), which {@code current_price} copies for today and the comparison date.
 * This class holds the one other rule: which finish's value a copy gets. The frontend mirrors it in
 * {@code lib/value.ts}. Pure, no database.
 */
public final class Valuation {
    private Valuation() {}

    /**
     * A foil copy is worth the foil value, a non-foil copy the non-foil value; when that finish has no value, the
     * other one's (foil-only printings have no non-foil price at all). Null when neither has a value.
     */
    public static Long copyValue(Long value, Long valueFoil, boolean foil) {
        return foil ? (valueFoil != null ? valueFoil : value) : (value != null ? value : valueFoil);
    }

    /** {@link #copyValue} as an SQL expression over the given columns; {@code foil} is an SQL condition. */
    public static String copyValueSql(String foil, String value, String valueFoil) {
        return "(CASE WHEN " + foil + " THEN COALESCE(" + valueFoil + ", " + value + ") ELSE COALESCE(" + value + ", "
                + valueFoil + ") END)";
    }
}
