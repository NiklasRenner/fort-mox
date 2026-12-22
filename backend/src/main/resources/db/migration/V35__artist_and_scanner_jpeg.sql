-- Who drew the art a listing shows (scryfall_card.artist), copied when products are linked: pages that show the art
-- without the full card have to name the artist.
ALTER TABLE product ADD COLUMN artist TEXT;

-- The app shows Scryfall's WebP pictures (image_normal, image_large, image_art_crop, image_back). The scanner compares
-- with the JPEGs its index was built from. Filled by the next Scryfall import (ScryfallSync.SCHEMA 11).
ALTER TABLE scryfall_card ADD COLUMN image_jpeg TEXT;
ALTER TABLE scryfall_card ADD COLUMN image_back_jpeg TEXT;
