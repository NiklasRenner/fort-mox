-- For the search box's is:gamechanger, legal:, banned: and restricted: filters (CardQuery).
-- Filled when Scryfall data is re-read (ScryfallSync.SCHEMA 5).
ALTER TABLE scryfall_card ADD COLUMN game_changer INTEGER;  -- 1 = on the Commander Game Changers list
ALTER TABLE scryfall_card ADD COLUMN legalities TEXT;       -- JSON {"modern":"legal",...} for CardQuery.FORMATS only
