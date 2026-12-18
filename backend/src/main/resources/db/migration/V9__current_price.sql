-- Today's prices per product, ready to show: one row per product, rebuilt by CurrentPrices after every product
-- rebuild. Non-foil numbers of foil-only printings are already left out (product.foil_only), and "price" is what the
-- card costs (non-foil trend, else foil trend) for sorting and price filters. History still reads price_point.
CREATE TABLE current_price (
    id_product      INTEGER PRIMARY KEY,
    trend           INTEGER, trend_foil      INTEGER,
    low             INTEGER, low_foil        INTEGER,
    avg7            INTEGER, avg7_foil       INTEGER,
    trend_prev      INTEGER, trend_foil_prev INTEGER,   -- about a week earlier (see CurrentPrices.dates)
    price           INTEGER
) WITHOUT ROWID;
