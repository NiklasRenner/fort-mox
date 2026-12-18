package dk.renner.vault.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** All money is stored as euro cents (long) to avoid floating point drift. */
public final class Money {
    private Money() {}

    /** Parses Cardmarket CSV amounts like "12,47", "0,05" or "1.234,50". */
    public static long parseCents(String text) {
        if (text == null || text.isBlank()) return 0;
        String s = text.trim().replace("EUR", "").trim();
        if (s.contains(",")) {
            s = s.replace(".", "").replace(',', '.');
        }
        return new BigDecimal(s).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    /** Converts a JSON price (euros as a double) to cents. Null stays null. */
    public static Long fromEuros(Double euros) {
        if (euros == null) return null;
        return Math.round(euros * 100.0);
    }
}
