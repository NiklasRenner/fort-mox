package dk.renner.vault.catalog;

import java.util.Arrays;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * How a Cardmarket product was tied to its Scryfall printing (column product.link_method), in the order
 * {@link CardLinker} tries them. {@code certain}: we know which card it is, so no "Variant" warning is shown
 * (stored per product as product.link_certain). {@code finishesKnown}: it is exactly that printing, so Scryfall's
 * finishes apply to this product too (a second listing may be just one of them). {@code samePrinting}: this listing
 * is that Scryfall printing (product.printing_id), so it is shown together with the printing's other listings;
 * otherwise it only borrows the art.
 */
public enum LinkMethod {
    /** Scryfall lists this exact Cardmarket product id. */
    CARDMARKET_ID(true, true, true),
    /** Pinned by you (table link_override). */
    MANUAL(true, true, true),
    /** The order line's collector number and the name point at one printing in the anchor set. */
    SAME_NUMBER(true, true, true),
    /** A printing Scryfall wrongly gave to another expansion's listing, given back. */
    FREED_PRINTING(true, true, true),
    /** A second Cardmarket listing of a printing another listing already holds. */
    OTHER_LISTING(true, false, true),
    /** An extra foil treatment of a printing (MH3 Commander ripple foil), foil only. */
    SPECIAL_FOIL(true, false, true),
    /** The expansion is a twin of a Scryfall set (foreign / alternate border): same card. */
    TWIN_SET(true, false, false),
    /** One of the seven cards banned in 2020: no art, no Scryfall link. */
    WITHDRAWN(true, false, false),
    /** Same name in the anchor set, but Scryfall doesn't list this exact product. */
    SAME_SET(false, false, false),
    /** Only the name matched: the card's regular printing. */
    NAME_ONLY(false, false, false),
    /** Nothing matched. */
    NONE(false, false, false);

    public final boolean certain;
    public final boolean finishesKnown;
    public final boolean samePrinting;

    LinkMethod(boolean certain, boolean finishesKnown, boolean samePrinting) {
        this.certain = certain;
        this.finishesKnown = finishesKnown;
        this.samePrinting = samePrinting;
    }

    /** SQL list of the methods that match, for {@code link_method IN ...}: "('CARDMARKET_ID', 'MANUAL')". */
    public static String sqlList(Predicate<LinkMethod> which) {
        return Arrays.stream(values()).filter(which).map(m -> "'" + m.name() + "'")
                .collect(Collectors.joining(", ", "(", ")"));
    }

    public static final String CERTAIN = sqlList(m -> m.certain);
    public static final String FINISHES_KNOWN = sqlList(m -> m.finishesKnown);
    public static final String SAME_PRINTING = sqlList(m -> m.samePrinting);
}
