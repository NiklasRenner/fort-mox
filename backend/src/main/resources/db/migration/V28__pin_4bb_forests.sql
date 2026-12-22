-- Fourth Edition Foreign Black Border Forests: Scryfall gives #376 and #377 the Cardmarket ids of World Championship
-- cards (see catalog/linking/StrayIds). Product order would pair them the wrong way round; the user checked the cards:
-- #376 is Cardmarket's V.3 (251140) and #377 is V.2 (251139). Pinned like a pick on the card page (and backed up).
INSERT OR IGNORE INTO link_override (id_product, scryfall_id, note, created_at) VALUES
    (251140, '37876a70-a403-4d59-83cb-e1df8688e61c', 'Checked by you: V.3 is #376', '2026-12-18T13:40:00Z'),
    (251139, '3f72315b-4c5c-45c2-a5af-30fcfe28bb95', 'Checked by you: V.2 is #377', '2026-12-18T13:40:00Z');
