-- Search terms that pick cards by oracle id (deck:, is:ownedcard, otag:) read a short list of ids once; with this
-- index SQLite looks those cards up instead of reading all of card_search. Kept by SearchIndex's rebuild (DELETE +
-- INSERT), which costs a little more for it.
CREATE INDEX idx_card_search_oracle ON card_search(oracle_id);
