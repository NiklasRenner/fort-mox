package dk.renner.vault.catalog;

import dk.renner.vault.catalog.linking.*;
import dk.renner.vault.ingest.IngestFinishedEvent;
import dk.renner.vault.shared.Activity;
import dk.renner.vault.shared.AppState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.StringJoiner;
import java.util.function.BiConsumer;

/**
 * Rebuilds the {@code product} table: for every Cardmarket product we know of (catalog, Scryfall, your orders)
 * pick the best name, set and art.
 * <ol>
 *   <li>EXACT: Scryfall lists the Cardmarket id for that printing.</li>
 *   <li>NAME: no id link, but a Scryfall card with the same name exists (art may be a different printing).</li>
 *   <li>NONE: Cardmarket data only.</li>
 * </ol>
 * Products that are in none of the MTG sources (e.g. Pokémon cards from mixed orders) get is_mtg = 0.
 */
@Component
public class CardLinker {
    private static final Logger log = LoggerFactory.getLogger(CardLinker.class);
    static final String FINGERPRINT_KEY = "linker.fingerprint";
    private final JdbcClient jdbc;
    private final AppState state;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final Activity activity;
    private final Products products;
    private final ExpansionAnchors anchors;
    private final NameMatching byName;
    private final StrayIds strays;
    private final SecondListings secondListings;
    private final SpecialPrintings special;
    private final Visibility visibility;
    private final Finishes finishes;

    public CardLinker(JdbcClient jdbc, JdbcTemplate template, TransactionTemplate tx, ApplicationEventPublisher events,
                      Activity activity, AppState state) {
        SetRules rules = SetRules.load();
        this.jdbc = jdbc;
        this.state = state;
        this.tx = tx;
        this.activity = activity;
        this.events = events;
        this.products = new Products(jdbc, template);
        this.anchors = new ExpansionAnchors(jdbc);
        this.byName = new NameMatching(jdbc);
        this.strays = new StrayIds(jdbc);
        this.secondListings = new SecondListings(jdbc, rules);
        this.special = new SpecialPrintings(jdbc, rules);
        this.visibility = new Visibility(jdbc);
        this.finishes = new Finishes(jdbc);
    }

    /** Runs before CurrentPrices' listener (Order), so prices are refreshed after a re-link, not before it. */
    @EventListener
    @Order(0)
    public void onIngestFinished(IngestFinishedEvent e) {
        rebuildIfNeeded();
    }

    /**
     * Also on startup, so improved linking rules apply to existing data after an upgrade, but only when something it
     * is built from changed since the last rebuild (see LinkFingerprint): otherwise the stored table is already right.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    public void onStartup() {
        rebuildIfNeeded();
    }

    /**
     * Rebuilds only when something the links are built from changed since the last rebuild (see LinkFingerprint):
     * new Cardmarket products or Scryfall cards, a product's first price in a finish, new order lines, a card newly in
     * your collection, your pins, or the rules and their code. Duplicate imports and ordinary price guides don't.
     */
    public void rebuildIfNeeded() {
        if (upToDate()) {
            log.info("Product table is up to date (no new data, rules or code since the last rebuild)");
            return;
        }
        rebuild();
    }

    public boolean upToDate() {
        return state.get(FINGERPRINT_KEY).map(LinkFingerprint.compute(jdbc)::equals).orElse(false);
    }

    /**
     * Rebuilds the product table: one row per Cardmarket product, linked to a Scryfall printing for art and
     * details. Every link records how it was made (product.link_method / link_note), strongest first:
     * <ol>
     *   <li>CARDMARKET_ID: Scryfall lists this exact Cardmarket product id.</li>
     *   <li>MANUAL: you picked the printing (table link_override).</li>
     *   <li>SAME_NUMBER: Cardmarket's collector number (from your order files) and name match exactly one printing in
     *       the anchor set. Cardmarket sometimes sells one printing as several products (etched foil, The List
     *       reprints), so this is as good as an id match; prices still come from the product itself.</li>
     *   <li>FREED_PRINTING: Scryfall gave this printing's Cardmarket id to a listing in another expansion (a gold-bordered
     *       World Championship card under Revised); the listings of the name in its own expansion take the printings
     *       left over, in product id order (see StrayIds).</li>
     *   <li>OTHER_LISTING: (after SAME_SET) the anchor set has only this one printing with the name and another
     *       product of the same expansion already carries its Cardmarket id: a second listing (stamp, foil treatment).</li>
     *   <li>WITHDRAWN: the seven cards Wizards banned in 2020 for racist depictions. Shown without art or a Scryfall
     *       link, as the community (and Scryfall) prefer.</li>
     *   <li>SAME_SET: the same card in the Scryfall set this Cardmarket expansion corresponds to.</li>
     *   <li>TWIN_SET: the expansion has no Scryfall equivalent but holds the same cards as a set (foreign or
     *       alternate-border printings such as Foreign White Border or Italian Legends): that set's printing.</li>
     *   <li>NAME_ONLY: only the name matched; the card's regular printing.</li>
     *   <li>NONE: nothing matched.</li>
     * </ol>
     * Expansions are anchored to Scryfall sets in cm_expansion first; that's what makes SAME_SET/TWIN_SET possible.
     */
    public synchronized void rebuild() {
        try (var busy = activity.start("Matching Cardmarket listings to Scryfall cards")) {
            rebuildProducts();
            events.publishEvent(new ProductsRebuiltEvent());  // current prices follow, still marked busy
        }
    }

    private void rebuildProducts() {
        long start = System.currentTimeMillis();
        var timings = new StringJoiner(", ");
        BiConsumer<String, Runnable> step = (name, rule) -> {
            long t = System.currentTimeMillis();
            rule.run();
            timings.add(name + " " + (System.currentTimeMillis() - t));
        };
        tx.executeWithoutResult(s -> {
            step.accept("products", products::buildProducts);
            step.accept("pins", products::applyOverrides);          // MANUAL
            step.accept("names", products::storeNames);
            step.accept("anchors", anchors::anchorExpansions);
            step.accept("stray ids", strays::dropStrayIds);           // Scryfall ids pointing into another expansion
            step.accept("by name", byName::run);                    // SAME_NUMBER, SAME_SET / TWIN_SET, NAME_ONLY
            step.accept("freed printings", strays::giveBackFreedPrintings); // FREED_PRINTING
            step.accept("set names", anchors::nameExpansions);
            step.accept("art series", visibility::hideArtSeries);
            step.accept("other listings", () -> {                   // OTHER_LISTING
                secondListings.linkOtherListingsInSet();
                secondListings.linkOtherListings();
            });
            step.accept("special foils", () -> {                    // SPECIAL_FOIL
                special.linkSpecialFoils();
                special.linkStarredFoils();
                special.linkSilverFoils();
                special.linkSilverFoilSiblings();
            });
            step.accept("the list", secondListings::linkListReprints);
            step.accept("etched", special::linkEtchedListings);     // SPECIAL_FOIL, etched
            step.accept("banned", special::withdrawBannedCards);     // WITHDRAWN
            step.accept("hidden", visibility::hideNonCollectables);
            step.accept("finishes", () -> {
                finishes.setFinishes();
                finishes.splitFinishListings();
                finishes.setFlags();
            });
            step.accept("dropped ids", strays::explainDroppedIds);
            state.put(FINGERPRINT_KEY, LinkFingerprint.compute(jdbc));  // same transaction: only a finished rebuild counts
        });
        log.info("Product table rebuilt in {} ms ({})", System.currentTimeMillis() - start, timings);
    }
}
