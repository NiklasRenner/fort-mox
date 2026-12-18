-- Printing-first: a Scryfall printing can have several Cardmarket listings (LotR Holiday Release sells the
-- non-foil and the holiday foil separately; MH1 retro frames have an etched listing). Set by CardLinker:
--   printing_id  the Scryfall printing this listing is known to be (LinkMethod.samePrinting), else NULL (stands alone)
--   finish       what this listing sells when Cardmarket split the printing: nonfoil | foil | etched; NULL = every
--                finish the printing has
ALTER TABLE product ADD COLUMN printing_id TEXT;
ALTER TABLE product ADD COLUMN finish TEXT;
CREATE INDEX idx_product_printing ON product(printing_id);
