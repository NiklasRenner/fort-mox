package dk.renner.vault.catalog;

/**
 * A card search: {@code q} in the search box's query language ({@link CardQuery}), which carries every filter, plus
 * how to show the results.
 *
 * @param unique one row per card instead of one per printing
 */
public record SearchQuery(String q, boolean unique, Sort sort, int limit, int offset) {

    public enum Sort { NAME, PRICE_DESC, PRICE_ASC, NEWEST, SET }

    public SearchQuery {
        q = q == null ? "" : q.trim();
        sort = sort == null ? Sort.NAME : sort;
    }
}
