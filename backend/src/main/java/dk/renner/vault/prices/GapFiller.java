package dk.renner.vault.prices;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns sparse daily snapshots into a continuous daily series.
 * A missing day gets, per field, the straight line between the nearest known value before and after it.
 * Days before the first or after the last known value are not invented. Pure function: easy to test.
 */
public final class GapFiller {
    private GapFiller() {}

    public static List<PricePoint> fill(List<PricePoint> known) {
        if (known.size() < 2) return List.copyOf(known);
        List<PricePoint> out = new ArrayList<>();
        for (int i = 0; i < known.size(); i++) {
            PricePoint a = known.get(i);
            out.add(a);
            if (i == known.size() - 1) break;
            PricePoint b = known.get(i + 1);
            long gap = ChronoUnit.DAYS.between(a.date(), b.date());
            for (long d = 1; d < gap; d++) {
                double t = (double) d / gap;
                Long[] values = new Long[a.values().length];
                for (int f = 0; f < values.length; f++) {
                    values[f] = interpolate(a.values()[f], b.values()[f], t);
                }
                out.add(new PricePoint(a.date().plusDays(d), values, true));
            }
        }
        return out;
    }

    private static Long interpolate(Long from, Long to, double t) {
        if (from == null || to == null) return null; // no basis to estimate on
        return Math.round(from + (to - from) * t);
    }
}
