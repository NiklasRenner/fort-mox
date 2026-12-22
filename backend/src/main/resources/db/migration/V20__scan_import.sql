-- Scanned cards waiting to be added to the collection (Scan > Add scanned cards). Every frame the live scanner keeps
-- joins the list; the user fixes card and finish there, then adds them all (or skips the ones already owned).
--   import_state        NULL = not in the list (Scan page photos, live scans from before this), pending, added, skipped
--   collection_item_id  the collection item made from it, once added
ALTER TABLE scan_photo ADD COLUMN import_state TEXT;
ALTER TABLE scan_photo ADD COLUMN collection_item_id INTEGER;
CREATE INDEX idx_scan_photo_import ON scan_photo(import_state);
