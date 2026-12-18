-- Cardmarket's price guide gives non-foil numbers even for printings that only exist in foil (e.g. retro-frame
-- Ranger-Captain of Eos: a non-foil "trend" frozen at 21,21 EUR). product.finishes holds Scryfall's finishes for
-- the printing when the link is certain (CardLinker); product_price hides non-foil prices for foil-only printings.
-- Read prices through product_price; price_point stays exactly as imported.
ALTER TABLE product ADD COLUMN finishes TEXT;

CREATE VIEW product_price AS
SELECT pp.id_product, pp.guide_date,
       CASE WHEN f.foil_only THEN NULL ELSE pp.low END    AS low,
       CASE WHEN f.foil_only THEN NULL ELSE pp.trend END  AS trend,
       CASE WHEN f.foil_only THEN NULL ELSE pp.avg END    AS avg,
       CASE WHEN f.foil_only THEN NULL ELSE pp.avg1 END   AS avg1,
       CASE WHEN f.foil_only THEN NULL ELSE pp.avg7 END   AS avg7,
       CASE WHEN f.foil_only THEN NULL ELSE pp.avg30 END  AS avg30,
       pp.low_foil, pp.trend_foil, pp.avg_foil, pp.avg1_foil, pp.avg7_foil, pp.avg30_foil
FROM price_point pp
LEFT JOIN (SELECT id_product,
                  (finishes IS NOT NULL AND ',' || finishes || ',' NOT LIKE '%,nonfoil,%') AS foil_only
           FROM product) f ON f.id_product = pp.id_product;
