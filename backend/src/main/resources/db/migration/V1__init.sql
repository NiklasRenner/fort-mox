-- Every file that has ever been ingested. Rows elsewhere point back here (origin tracking).
CREATE TABLE source_file (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    sha256        TEXT    NOT NULL UNIQUE,   -- same bytes twice = same file, never re-imported
    file_name     TEXT    NOT NULL,
    kind          TEXT    NOT NULL,          -- ORDER_CSV | PRICE_GUIDE | PRODUCT_CATALOG
    size_bytes    INTEGER NOT NULL,
    imported_at   TEXT    NOT NULL,
    summary       TEXT                       -- human readable result of the import
);

-- ---------- catalog ----------

-- Cardmarket's product catalog (products_singles_*.json). idProduct is the key used by prices and orders.
CREATE TABLE cm_product (
    id_product    INTEGER PRIMARY KEY,
    name          TEXT    NOT NULL,
    id_expansion  INTEGER,
    id_metacard   INTEGER,
    date_added    TEXT
);
CREATE INDEX idx_cm_product_name ON cm_product(name COLLATE NOCASE);
CREATE INDEX idx_cm_product_metacard ON cm_product(id_metacard);

-- Subset of Scryfall's "default cards" bulk data: one row per printing.
CREATE TABLE scryfall_card (
    id               TEXT PRIMARY KEY,
    oracle_id        TEXT,
    cardmarket_id    INTEGER,
    name             TEXT NOT NULL,
    set_code         TEXT NOT NULL,
    set_name         TEXT NOT NULL,
    collector_number TEXT NOT NULL,
    rarity           TEXT,
    released_at      TEXT,
    mana_cost        TEXT,
    type_line        TEXT,
    oracle_text      TEXT,
    flavor_text      TEXT,
    artist           TEXT,
    image_normal     TEXT,
    image_large      TEXT,
    image_art_crop   TEXT,
    image_back       TEXT,                   -- back face for double faced cards
    finishes         TEXT,                   -- e.g. "nonfoil,foil"
    frame_effects    TEXT,
    promo            INTEGER NOT NULL DEFAULT 0,
    full_art         INTEGER NOT NULL DEFAULT 0,
    scryfall_uri     TEXT,
    cardmarket_uri   TEXT
);
CREATE INDEX idx_scry_cardmarket ON scryfall_card(cardmarket_id);
CREATE INDEX idx_scry_oracle ON scryfall_card(oracle_id);
CREATE INDEX idx_scry_name ON scryfall_card(name COLLATE NOCASE);

-- ---------- prices ----------

-- One row per distinct price guide (identified by Cardmarket's createdAt date).
CREATE TABLE price_snapshot (
    guide_date      TEXT PRIMARY KEY,         -- yyyy-MM-dd
    created_at      TEXT NOT NULL,
    source_file_id  INTEGER NOT NULL REFERENCES source_file(id),
    product_count   INTEGER NOT NULL
);

-- Prices are stored in euro cents. NULL = Cardmarket had no value.
CREATE TABLE price_point (
    id_product  INTEGER NOT NULL,
    guide_date  TEXT    NOT NULL,
    low         INTEGER, trend      INTEGER, avg      INTEGER,
    avg1        INTEGER, avg7       INTEGER, avg30    INTEGER,
    low_foil    INTEGER, trend_foil INTEGER, avg_foil INTEGER,
    avg1_foil   INTEGER, avg7_foil  INTEGER, avg30_foil INTEGER,
    PRIMARY KEY (id_product, guide_date)
) WITHOUT ROWID;
CREATE INDEX idx_price_point_date ON price_point(guide_date);

-- ---------- orders ----------

CREATE TABLE purchase_order (
    order_id          TEXT PRIMARY KEY,        -- Cardmarket's OrderID, globally unique
    source_file_id    INTEGER NOT NULL REFERENCES source_file(id),
    seller_username   TEXT,
    seller_country    TEXT,
    purchased_at      TEXT NOT NULL,
    article_count     INTEGER NOT NULL,
    merchandise_cents INTEGER NOT NULL,
    shipping_cents    INTEGER NOT NULL,
    fee_cents         INTEGER NOT NULL,
    total_cents       INTEGER NOT NULL,
    currency          TEXT NOT NULL
);

CREATE TABLE order_line (
    id                INTEGER PRIMARY KEY AUTOINCREMENT,
    order_id          TEXT    NOT NULL REFERENCES purchase_order(order_id),
    line_no           INTEGER NOT NULL,
    id_product        INTEGER NOT NULL,
    quantity          INTEGER NOT NULL,
    name              TEXT    NOT NULL,
    expansion         TEXT,
    collector_number  TEXT,
    rarity            TEXT,
    condition         TEXT,
    language          TEXT,
    foil              INTEGER NOT NULL DEFAULT 0,
    signed            INTEGER NOT NULL DEFAULT 0,
    altered           INTEGER NOT NULL DEFAULT 0,
    unit_price_cents  INTEGER NOT NULL,
    kind              TEXT    NOT NULL,         -- SINGLE | OTHER (sealed, accessories, other games)
    raw_description   TEXT    NOT NULL,
    collection_status TEXT,                     -- NULL = not decided yet | ADDED | DECLINED
    UNIQUE (order_id, line_no)
);
CREATE INDEX idx_order_line_product ON order_line(id_product);

-- ---------- collection ----------

CREATE TABLE collection_item (
    id                 INTEGER PRIMARY KEY AUTOINCREMENT,
    id_product         INTEGER NOT NULL,
    quantity           INTEGER NOT NULL CHECK (quantity > 0),
    foil               INTEGER NOT NULL DEFAULT 0,
    condition          TEXT,
    language           TEXT,
    unit_price_cents   INTEGER,              -- what you paid, if known
    acquired_on        TEXT,
    source_order_line  INTEGER UNIQUE REFERENCES order_line(id),  -- an order line is added at most once
    note               TEXT,
    added_at           TEXT NOT NULL
);
CREATE INDEX idx_collection_product ON collection_item(id_product);

-- ---------- derived ----------

-- One row per Cardmarket product we know of, with the best display data we have.
-- Fully rebuilt by CardLinker from cm_product + scryfall_card + order_line; never edited by hand.
CREATE TABLE product (
    id_product        INTEGER PRIMARY KEY,
    name              TEXT NOT NULL,
    set_name          TEXT,
    set_code          TEXT,
    collector_number  TEXT,
    rarity            TEXT,
    released_at       TEXT,
    oracle_id         TEXT,
    scryfall_id       TEXT,
    match_type        TEXT NOT NULL,   -- EXACT (Scryfall knows this Cardmarket id) | NAME (matched by name) | NONE
    image_normal      TEXT,
    image_art_crop    TEXT,
    is_mtg            INTEGER NOT NULL
);
CREATE INDEX idx_product_name ON product(name COLLATE NOCASE);
CREATE INDEX idx_product_oracle ON product(oracle_id);

-- Small key/value store for things like "last Scryfall sync".
CREATE TABLE app_state (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
