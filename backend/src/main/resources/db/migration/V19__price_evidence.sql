-- What card linking needs from prices, and nothing more: which products Cardmarket has ever priced, and in which
-- finish (a listing only ever priced as foil is a special foil, and so on). PriceRepository keeps it as guides come
-- in; the flags only ever turn on. Linking reads this small table instead of every price row, and LinkFingerprint
-- summarises it, so a new price guide only causes a re-link when it brings some product's first price in a finish.
CREATE TABLE price_evidence (
    id_product  INTEGER PRIMARY KEY,
    has_nonfoil INTEGER NOT NULL,   -- some guide had a non-foil trend
    has_foil    INTEGER NOT NULL    -- some guide had a foil trend
) WITHOUT ROWID;

INSERT INTO price_evidence (id_product, has_nonfoil, has_foil)
SELECT id_product, MAX(trend IS NOT NULL), MAX(trend_foil IS NOT NULL) FROM price_point GROUP BY id_product;
