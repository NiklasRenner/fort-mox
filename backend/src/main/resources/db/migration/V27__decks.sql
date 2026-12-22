-- Decks you build (deck builder, Moxfield text import/export). Your own data: backed up by sync/UserDataSnapshot.
CREATE TABLE deck (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    name        TEXT NOT NULL,
    format      TEXT NOT NULL DEFAULT 'commander',   -- a CardQuery.FORMATS key, used for the legality check
    description TEXT,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL
);

-- One row per printing + finish on a board. Cards are Scryfall printings (what Moxfield's "(SET) 123" names),
-- not Cardmarket listings: a printing Cardmarket doesn't sell can still be in a deck, it just has no price.
CREATE TABLE deck_card (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    deck_id     INTEGER NOT NULL REFERENCES deck(id) ON DELETE CASCADE,
    board       TEXT    NOT NULL,                     -- commander | main | maybe
    scryfall_id TEXT    NOT NULL,                     -- scryfall_card.id
    finish      TEXT    NOT NULL DEFAULT 'nonfoil',   -- nonfoil | foil | etched
    quantity    INTEGER NOT NULL CHECK (quantity > 0),
    added_at    TEXT    NOT NULL,
    UNIQUE (deck_id, board, scryfall_id, finish)
);
CREATE INDEX idx_deck_card_deck ON deck_card(deck_id);

-- Deck import looks printings up by set + collector number (Moxfield's "(PIP) 529"); Scryfall's set codes are lower case.
CREATE INDEX idx_scry_set_number ON scryfall_card(set_code, collector_number);
