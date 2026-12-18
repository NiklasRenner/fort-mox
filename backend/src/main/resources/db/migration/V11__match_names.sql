-- Names as compared and what kind of thing each is (see CardNames), stored so linking compares plain columns.
-- scryfall_card: filled by CardLinker for rows that don't have them yet. product: set on every rebuild.
ALTER TABLE scryfall_card ADD COLUMN match_name TEXT;
ALTER TABLE scryfall_card ADD COLUMN kind TEXT;
CREATE INDEX idx_scryfall_match_name ON scryfall_card(match_name);
ALTER TABLE product ADD COLUMN match_name TEXT;   -- CardNames.cardmarketMatchName
ALTER TABLE product ADD COLUMN base_name TEXT;    -- CardNames.cardmarketBase
ALTER TABLE product ADD COLUMN version INTEGER;   -- "(V.n)"
ALTER TABLE product ADD COLUMN token INTEGER;     -- named as a token: matched with Scryfall's tokens
ALTER TABLE product ADD COLUMN kind TEXT;         -- CardNames.Kind by name
