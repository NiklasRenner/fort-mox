-- For the search box's i: filter (Commander colour identity, CardQuery). Filled when Scryfall data is re-read
-- (ScryfallSync.SCHEMA 6).
ALTER TABLE scryfall_card ADD COLUMN color_identity TEXT;  -- WUBRG letters in that order, '' = colourless, NULL = unknown
