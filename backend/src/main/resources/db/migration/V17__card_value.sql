-- What a copy is worth, per finish: the higher of Cardmarket's trend and low price. Trend lags behind sudden spikes,
-- and low alone is too low (it includes foreign-language and badly played copies), so the max of the two follows a
-- spike without dropping to the cheapest bad copy. Computed by CurrentPrices, today and about a month earlier.
ALTER TABLE current_price ADD COLUMN value           INTEGER;
ALTER TABLE current_price ADD COLUMN value_foil      INTEGER;
ALTER TABLE current_price ADD COLUMN value_prev      INTEGER;
ALTER TABLE current_price ADD COLUMN value_foil_prev INTEGER;
