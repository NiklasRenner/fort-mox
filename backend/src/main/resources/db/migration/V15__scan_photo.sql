-- Photos taken on the Scan page: a labelled dataset for trying out card recognition later.
-- The image files live in <data-dir>/scans; this table holds what each photo shows and how it was taken.
-- No foreign keys: product is rebuilt by CardLinker and scryfall_card is replaced on sync, a label must survive both.
CREATE TABLE scan_photo (
    id            INTEGER PRIMARY KEY,
    file          TEXT NOT NULL UNIQUE,         -- path under <data-dir>/scans, e.g. 2026-12-17/0001-ab12cd34.jpg
    sha256        TEXT NOT NULL UNIQUE,         -- the same photo uploaded twice is stored once
    content_type  TEXT NOT NULL,
    bytes         INTEGER NOT NULL,
    original_name TEXT,                         -- as the phone named it
    taken_at      TEXT NOT NULL,                -- when it was uploaded (ISO instant)
    id_product    INTEGER,                      -- label: the Cardmarket listing picked, if any
    printing_id   TEXT,                         -- label: the Scryfall printing (scryfall_card.id)
    finish        TEXT,                         -- label: nonfoil / foil / etched
    sleeve        TEXT,                         -- none / single / double
    lighting      TEXT,                         -- free text, e.g. daylight, lamp, flash
    notes         TEXT
);
CREATE INDEX idx_scan_photo_printing ON scan_photo(printing_id);
