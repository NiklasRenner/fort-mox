-- Fields for the search box's t: d: m: c: filters (CardQuery). Filled when Scryfall data is re-read (ScryfallSync.SCHEMA 4).
ALTER TABLE scryfall_card ADD COLUMN cmc REAL;      -- mana value
ALTER TABLE scryfall_card ADD COLUMN colors TEXT;   -- WUBRG letters in that order, '' = colourless, NULL = unknown
