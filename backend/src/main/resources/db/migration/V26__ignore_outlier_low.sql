-- The value rule gets one exception: a low more than 10 times the trend is ignored (value = trend). That is almost
-- always a lone seller listing the only copies at a silly price (new Star Trek cards at 1,000 EUR, a 7,800 EUR Terror
-- of the Peaks), which the trend never follows. Real spikes stay: when Griselbrand was unbanned its low went to about
-- 2-5x the trend, and the trend itself rose. Otherwise as V18: the higher of trend and low, none without a trend.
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
       CASE WHEN p.foil_only = 1 THEN NULL
            WHEN pp.low > 10 * pp.trend THEN pp.trend
            ELSE MAX(pp.trend, COALESCE(pp.low, pp.trend)) END                 AS value,
       CASE WHEN pp.low_foil > 10 * pp.trend_foil THEN pp.trend_foil
            ELSE MAX(pp.trend_foil, COALESCE(pp.low_foil, pp.trend_foil)) END  AS value_foil
FROM price_point pp JOIN product p ON p.id_product = pp.id_product;
