-- A card's value is defined here and nowhere else: per finish, the higher of Cardmarket's trend and low price
-- (trend lags behind spikes; low alone includes foreign-language and played copies). No trend means no value: a lone
-- low can be a placeholder listing (a pre-release card listed at 100,000 EUR). SQLite's two-argument MAX is NULL
-- when either side is, hence COALESCE(low, trend).
-- Every reader of prices goes through this view: current_price (CurrentPrices), collection value history, market
-- movers. The foil-only rule (no non-foil numbers for printings that only come in foil) is applied here too.
DROP VIEW product_price;

CREATE VIEW product_price AS
SELECT pp.id_product, pp.guide_date,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.low END   AS low,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.trend END AS trend,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg END   AS avg,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg1 END  AS avg1,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg7 END  AS avg7,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg30 END AS avg30,
       pp.low_foil, pp.trend_foil, pp.avg_foil, pp.avg1_foil, pp.avg7_foil, pp.avg30_foil,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE MAX(pp.trend, COALESCE(pp.low, pp.trend)) END AS value,
       MAX(pp.trend_foil, COALESCE(pp.low_foil, pp.trend_foil))                             AS value_foil
FROM price_point pp JOIN product p ON p.id_product = pp.id_product;
