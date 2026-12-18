package dk.renner.vault.prices;

/**
 * Periods of Magic's history, by the release date of a printing's set (Scryfall {@code released_at}), so old
 * printings such as Alpha/Beta can be kept apart from the cards people play today.
 * The boundary is 8th Edition (28 July 2003): the modern card frame, and the first set legal in the Modern format.
 */
public enum Era {
    ALL, MODERN, PRE_MODERN;

    public static final String MODERN_START = "2003-07-28";

    /** SQL condition on a {@code released_at} column; printings with no known date only show under ALL. */
    String condition(String releasedAt) {
        return switch (this) {
            case ALL -> "1 = 1";
            case MODERN -> releasedAt + " >= '" + MODERN_START + "'";
            case PRE_MODERN -> releasedAt + " < '" + MODERN_START + "'";
        };
    }
}
