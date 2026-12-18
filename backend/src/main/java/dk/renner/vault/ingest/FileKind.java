package dk.renner.vault.ingest;

public enum FileKind {
    ORDER_CSV,        // Cardmarket "Purchased Orders/Shipments" export
    PRICE_GUIDE,      // Cardmarket price_guide_*.json
    PRODUCT_CATALOG,  // Cardmarket products_singles_*.json
    UNKNOWN
}
