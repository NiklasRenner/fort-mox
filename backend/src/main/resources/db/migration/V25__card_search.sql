-- A narrow copy of what search filters on: one row per visible MTG product, with its Scryfall card's search fields.
-- Search used to join every product to the wide scryfall_card table (art URLs, flavour text, ...) on each query;
-- that join was most of the time of every non-name search. Rebuilt by catalog/SearchIndex.
CREATE TABLE card_search (
    id_product     INTEGER PRIMARY KEY,
    printing_key   TEXT    NOT NULL,   -- COALESCE(printing_id, id_product): listings of one printing share it
    listing_rank   INTEGER NOT NULL,   -- 1 = the listing that shows the printing (CatalogRepository.LISTING_ORDER)
    oracle_id      TEXT,
    name           TEXT    NOT NULL,
    set_code       TEXT,
    set_name       TEXT,
    rarity         TEXT,
    released_at    TEXT,
    has_image      INTEGER NOT NULL,
    link_certain   INTEGER NOT NULL,
    type_line      TEXT,
    oracle_text    TEXT,
    cmc            REAL,
    colors         TEXT,
    color_identity TEXT,
    game_changer   INTEGER,
    legalities     TEXT
);
