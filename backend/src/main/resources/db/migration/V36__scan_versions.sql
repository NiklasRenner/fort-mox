-- When the scanner can't tell which version of a card it saw (the regular one or a stamped promo, or two reprints with
-- the same art), the versions it could be: printing ids, comma-separated, the suggested one first. NULL: settled.
-- Asked on Add scanned cards; cleared when the user picks one.
ALTER TABLE scan_photo ADD COLUMN version_options TEXT;
