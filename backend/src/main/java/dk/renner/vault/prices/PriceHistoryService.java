package dk.renner.vault.prices;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

@Service
public class PriceHistoryService {
    private final PriceRepository prices;

    public PriceHistoryService(PriceRepository prices) {
        this.prices = prices;
    }

    /**
     * Daily history for one product. With {@code fillGaps} every day between the first and last snapshot
     * is present; missing days are interpolated and flagged as estimated.
     */
    public List<PricePoint> history(int idProduct, int days, boolean fillGaps) {
        LocalDate to = prices.latestDate().orElse(LocalDate.now());
        LocalDate from = days <= 0 ? LocalDate.of(2000, 1, 1) : to.minusDays(days);
        List<PricePoint> known = prices.history(idProduct, from, to);
        return fillGaps ? GapFiller.fill(known) : known;
    }
}
