-- Cardmarket writes 0 when it has no price. Early imports stored those as 0 cents; treat them as missing.
UPDATE price_point SET
    low        = NULLIF(low, 0),        trend      = NULLIF(trend, 0),      avg      = NULLIF(avg, 0),
    avg1       = NULLIF(avg1, 0),       avg7       = NULLIF(avg7, 0),       avg30    = NULLIF(avg30, 0),
    low_foil   = NULLIF(low_foil, 0),   trend_foil = NULLIF(trend_foil, 0), avg_foil = NULLIF(avg_foil, 0),
    avg1_foil  = NULLIF(avg1_foil, 0),  avg7_foil  = NULLIF(avg7_foil, 0),  avg30_foil = NULLIF(avg30_foil, 0)
WHERE 0 IN (low, trend, avg, avg1, avg7, avg30, low_foil, trend_foil, avg_foil, avg1_foil, avg7_foil, avg30_foil);
