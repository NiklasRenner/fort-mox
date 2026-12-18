package dk.renner.vault.web;

import dk.renner.vault.catalog.BackgroundSync;
import dk.renner.vault.catalog.CatalogRepository;

import dk.renner.vault.prices.PriceRepository;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

@RestController
@RequestMapping("/api")
public class StatusController {
    private final CatalogRepository catalog;
    private final PriceRepository prices;
    private final BackgroundSync sync;
    private final dk.renner.vault.shared.Activity activity;

    public StatusController(CatalogRepository catalog, PriceRepository prices, BackgroundSync sync,
                            dk.renner.vault.shared.Activity activity) {
        this.catalog = catalog;
        this.activity = activity;
        this.prices = prices;
        this.sync = sync;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>(catalog.counts());
        m.put("prices", prices.stats());
        m.put("sync", sync.status());
        m.put("busy", activity.running());
        return m;
    }

    @GetMapping("/prices/dates")
    public Object priceDates() {
        return prices.snapshotDates();
    }

    /** Starts a download in the background; poll /api/status for progress. */
    @PostMapping("/sync/{what}")
    public Map<String, Object> trigger(@PathVariable String what) {
        Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
            switch (what) {
                case "prices" -> sync.downloadPriceGuide();
                case "catalog" -> sync.refreshCatalog();
                default -> throw new IllegalArgumentException(what);
            }
            return null;
        });
        return sync.status();
    }
}
