-- Extra Scryfall fields used to pick "regular" art and to recognise Art Series cards.
ALTER TABLE scryfall_card ADD COLUMN layout TEXT;
ALTER TABLE scryfall_card ADD COLUMN digital INTEGER NOT NULL DEFAULT 0;
ALTER TABLE scryfall_card ADD COLUMN border_color TEXT;

-- Products we never show (Art Series cards). Set by CardLinker.
ALTER TABLE product ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0;

-- Force a fresh Scryfall download on next start so the new columns get filled.
DELETE FROM app_state WHERE key = 'scryfall.syncedAt';
