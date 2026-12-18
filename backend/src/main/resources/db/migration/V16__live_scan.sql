-- Live scanner (Scan > Live): every captured frame is kept as a scan_photo, with what the recogniser guessed, so
-- scanning sessions become test data. The label columns from V15 hold the final answer.
ALTER TABLE scan_photo ADD COLUMN source TEXT NOT NULL DEFAULT 'photo';  -- photo (Scan page upload) / live (scanner)
ALTER TABLE scan_photo ADD COLUMN guide TEXT;                -- the on-screen guide as fractions of the frame: "x,y,w,h"
ALTER TABLE scan_photo ADD COLUMN guess_printing_id TEXT;    -- the recogniser's answer (scryfall_card.id), NULL = none
ALTER TABLE scan_photo ADD COLUMN guess_inliers INTEGER;     -- its SIFT score (see CardRecognizer.SURE / MAYBE)
ALTER TABLE scan_photo ADD COLUMN guess_ms INTEGER;          -- how long recognition took
ALTER TABLE scan_photo ADD COLUMN confirmed INTEGER NOT NULL DEFAULT 0;  -- 1 once the user accepted or fixed the label
