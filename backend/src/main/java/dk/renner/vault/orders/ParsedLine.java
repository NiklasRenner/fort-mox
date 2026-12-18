package dk.renner.vault.orders;

/** One article inside an order, e.g. "1x The Aetherspark (Aetherdrift) - 231 - Mythic - NM - English - 11,98 EUR". */
public record ParsedLine(
        int lineNo,
        int idProduct,
        int quantity,
        String name,
        String expansion,
        String collectorNumber,
        String rarity,
        String condition,
        String language,
        boolean foil,
        boolean signed,
        boolean altered,
        long unitPriceCents,
        Kind kind,
        String rawDescription
) {
    public enum Kind {
        SINGLE, // a single card with a condition (could still be another game, e.g. Pokémon)
        OTHER   // sealed product, accessories, etc.
    }
}
