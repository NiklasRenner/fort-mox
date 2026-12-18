-- Special foil treatments (Scryfall's promo_types: surgefoil, silverfoil, ripplefoil, ...; see Treatments).
-- scryfall_card.promo_types is filled from the Scryfall bulk file (re-read once on startup for existing data);
-- foil_treatment is the treatment that printing's foil has. product.foil_treatment: the treatment of this
-- listing's foil, where we know it (set by CardLinker).
ALTER TABLE scryfall_card ADD COLUMN promo_types TEXT;
ALTER TABLE scryfall_card ADD COLUMN foil_treatment TEXT;
ALTER TABLE product ADD COLUMN foil_treatment TEXT;
