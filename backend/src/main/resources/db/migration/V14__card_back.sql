-- Scryfall's id of a single-faced card's back (the usual Magic back, or e.g. Collector's Edition's own); images at
-- backs.scryfall.io. Filled by the next Scryfall import (ScryfallSync.SCHEMA 3 re-reads the downloaded file).
ALTER TABLE scryfall_card ADD COLUMN card_back_id TEXT;
-- Back face of a double-faced card, copied from its Scryfall card by CardLinker so card lists needn't join for it
ALTER TABLE product ADD COLUMN image_back TEXT;
