-- Linking rules look products up by their Scryfall printing (second listings, split finishes).
CREATE INDEX idx_product_scryfall ON product(scryfall_id);
