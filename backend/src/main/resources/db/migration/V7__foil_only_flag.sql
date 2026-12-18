-- V6's view looked foil-only-ness up through a sub-select, which SQLite re-ran for every row when the view sat on
-- the right of a LEFT JOIN (search, price sorts): seconds to minutes. A plain flag on product is a direct lookup.
-- CatalogRepository applies the flag inline (FOIL_ONLY_AWARE); other readers can still use product_price.
DROP VIEW product_price;
ALTER TABLE product ADD COLUMN foil_only INTEGER NOT NULL DEFAULT 0;
UPDATE product SET foil_only = (finishes IS NOT NULL AND ',' || finishes || ',' NOT LIKE '%,nonfoil,%');

CREATE VIEW product_price AS
SELECT pp.id_product, pp.guide_date,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.low END   AS low,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.trend END AS trend,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg END   AS avg,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg1 END  AS avg1,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg7 END  AS avg7,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg30 END AS avg30,
       pp.low_foil, pp.trend_foil, pp.avg_foil, pp.avg1_foil, pp.avg7_foil, pp.avg30_foil
FROM price_point pp JOIN product p ON p.id_product = pp.id_product;
