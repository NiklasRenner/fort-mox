-- Card identity made explicit: every product records HOW it was linked to a Scryfall printing, and every
-- Cardmarket expansion records which Scryfall set it corresponds to and why. See CardLinker.

-- How the product was linked (CARDMARKET_ID | MANUAL | SAME_SET | TWIN_SET | NAME_ONLY | NONE) and a readable why.
ALTER TABLE product ADD COLUMN link_method TEXT;
ALTER TABLE product ADD COLUMN link_note TEXT;
ALTER TABLE product ADD COLUMN id_expansion INTEGER;

-- Derived, rebuilt with product. Cardmarket's product list has expansion ids but no names, so each expansion is
-- anchored to a Scryfall set: LINKED = most of its products carry that set's Cardmarket ids;
-- SAME_CARDS = none do, but it holds (nearly) the same cards as that set (foreign/alternate-border printings).
CREATE TABLE cm_expansion (
    id_expansion     INTEGER PRIMARY KEY,
    name             TEXT,            -- Cardmarket's own name when an order file told us, else null
    anchor_set_code  TEXT,
    anchor_set_name  TEXT,
    anchor_method    TEXT,            -- LINKED | SAME_CARDS | null
    coverage         REAL,            -- LINKED: share of products linked by id; SAME_CARDS: share of names found in the set
    products         INTEGER NOT NULL,
    exact            INTEGER NOT NULL
);

-- Your own corrections: "this Cardmarket product is that Scryfall printing". User data, part of the backup.
CREATE TABLE link_override (
    id_product   INTEGER PRIMARY KEY,
    scryfall_id  TEXT NOT NULL,
    note         TEXT,
    created_at   TEXT NOT NULL
);
