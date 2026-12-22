-- Every copy has a condition and the day you got it. Scanned cards were added without either: they get EX, and
-- the day they were scanned. That is the day they were added (checked against the scan photos), in the PC's time zone.
UPDATE collection_item SET condition = 'EX' WHERE TRIM(COALESCE(condition, '')) = '';
UPDATE collection_item SET acquired_on = COALESCE(DATE(added_at, 'localtime'), DATE('now', 'localtime')) WHERE TRIM(COALESCE(acquired_on, '')) = '';

ALTER TABLE collection_item ALTER COLUMN condition SET NOT NULL;
ALTER TABLE collection_item ALTER COLUMN acquired_on SET NOT NULL;
