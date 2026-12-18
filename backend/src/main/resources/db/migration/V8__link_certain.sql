-- Whether we know which card a product is (see LinkMethod.certain); set by CardLinker on every rebuild.
ALTER TABLE product ADD COLUMN link_certain INTEGER NOT NULL DEFAULT 0;
UPDATE product SET link_certain = link_method IN ('CARDMARKET_ID', 'MANUAL', 'SAME_NUMBER', 'OTHER_LISTING', 'TWIN_SET', 'WITHDRAWN');
