package dk.renner.vault.catalog;

import java.util.List;

/**
 * Everything the card search can filter and sort on. Empty/null fields mean "don't filter".
 *
 * @param unique       one row per card instead of one per printing
 * @param rarities     Scryfall rarities (common, uncommon, rare, mythic, special, bonus)
 * @param owned        whether the printing is in the collection
 * @param minPrice     cents, compared with the trend price (foil trend for foil-only printings)
 * @param releasedFrom yyyy-MM-dd, inclusive
 */
public record SearchQuery(String q, String set, boolean unique, Sort sort, int limit, int offset,
                          List<String> rarities, Owned owned, Long minPrice, Long maxPrice,
                          String releasedFrom, String releasedTo) {

    public enum Sort { RELEVANCE, NAME, PRICE_DESC, PRICE_ASC, NEWEST }

    public enum Owned { ANY, OWNED, UNOWNED }

    public SearchQuery {
        q = q == null ? "" : q.trim();
        set = set == null ? "" : set.trim();
        sort = sort == null ? Sort.RELEVANCE : sort;
        rarities = rarities == null ? List.of() : rarities.stream().map(String::trim).filter(r -> !r.isEmpty()).toList();
        owned = owned == null ? Owned.ANY : owned;
        releasedFrom = releasedFrom == null ? "" : releasedFrom.trim();
        releasedTo = releasedTo == null ? "" : releasedTo.trim();
    }

    /** Convenience for plain name searches (tests, internal callers). */
    public static SearchQuery name(String q, boolean unique, Sort sort) {
        return new SearchQuery(q, "", unique, sort, 60, 0, List.of(), Owned.ANY, null, null, "", "");
    }
}
