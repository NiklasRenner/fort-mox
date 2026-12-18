package dk.renner.vault.prices;

/** Column order of {@link PricePoint#values()}. Mirrors Cardmarket's price guide fields. */
public enum PriceField {
    LOW, TREND, AVG, AVG1, AVG7, AVG30,
    LOW_FOIL, TREND_FOIL, AVG_FOIL, AVG1_FOIL, AVG7_FOIL, AVG30_FOIL
}
