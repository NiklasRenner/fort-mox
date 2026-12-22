-- What a card does (removal, ramp, ...), per oracle card, from Scryfall Tagger via ScryfallTags.
-- Downloadable again at any time, so not part of the backup. Labels are listed in card-tags.txt.
CREATE TABLE card_tag (
    tag       TEXT NOT NULL,   -- our label, e.g. 'removal'
    oracle_id TEXT NOT NULL,
    PRIMARY KEY (tag, oracle_id)
) WITHOUT ROWID;
CREATE INDEX card_tag_oracle ON card_tag (oracle_id);
