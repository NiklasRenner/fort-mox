-- The number in a card's bottom right corner: power/toughness ("4/3"), a planeswalker's loyalty or a battle's defense.
-- Two-faced cards have one per face, like type_line: "0/2 // 5", and " // 9/7" when only the back has one.
-- Filled when Scryfall data is re-read (ScryfallSync.SCHEMA 9).
ALTER TABLE scryfall_card ADD COLUMN stats TEXT;
