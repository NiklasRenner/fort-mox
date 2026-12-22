-- Scryfall's flavor_name: the other name a crossover printing carries on the card (Secret Lair Marvel, Godzilla, ...;
-- e.g. Arcane Signet sld 908 is printed as "Earth's Mightiest Emblem"). Search matches it and the scanner reads it.
-- Filled when Scryfall data is re-read (ScryfallSync.SCHEMA 8); card_search gets it on its next rebuild.
ALTER TABLE scryfall_card ADD COLUMN flavor_name TEXT;
ALTER TABLE card_search ADD COLUMN flavor_name TEXT;
