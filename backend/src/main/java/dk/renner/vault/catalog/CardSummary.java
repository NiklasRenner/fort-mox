package dk.renner.vault.catalog;

/**
 * Everything a card tile needs. Prices are euro cents from the latest price guide; {@code *Prev} are from the guide
 * {@code PriceDates.Window.RECENT} earlier, so the UI can show the change. {@code value*} is what a copy is worth in
 * that finish (the product_price view defines it; null without a trend); which finish a copy uses is
 * {@code prices.Valuation.copyValue}.
 */
public record CardSummary(
        int idProduct,
        String name,
        String setName,
        String setCode,
        String collectorNumber,
        String rarity,
        String releasedAt,
        String oracleId,
        String matchType,
        String imageNormal,
        String imageArtCrop,
        Long trend,
        Long trendFoil,
        Long low,
        Long lowFoil,
        Long avg7,
        Long avg7Foil,
        Long trendPrev,
        Long trendFoilPrev,
        Long value,
        Long valueFoil,
        Long valuePrev,
        Long valueFoilPrev,
        /** How this product was tied to its Scryfall printing: see CardLinker. */
        LinkMethod linkMethod,
        /** {@link LinkMethod#certain}: we know which card this is. */
        boolean linkCertain,
        String linkNote,
        /** The Scryfall printing this listing is (see LinkMethod.samePrinting); null when it only borrows the art. */
        String printingId,
        /** What this listing sells when Cardmarket split its printing: nonfoil, foil or etched; null = every finish. */
        String finish,
        /** Scryfall's name for this listing's special foil (surgefoil, silverfoil, ...; see Treatments), if any. */
        String foilTreatment,
        /** Back face of a double-faced card (same size as imageNormal), else null. */
        String imageBack,
        /** Who drew the art shown; art without the full card needs this credit next to it (Scryfall's image rules). */
        String artist
) {}
