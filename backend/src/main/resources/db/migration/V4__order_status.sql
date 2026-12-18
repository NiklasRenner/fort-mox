-- Orders can be marked as refunded (e.g. fake cards) or never received. Their cards then drop out of the
-- collection without being deleted, so unmarking the order brings them back exactly as they were.
ALTER TABLE purchase_order ADD COLUMN status TEXT;        -- NULL = normal | REFUNDED | NOT_RECEIVED
ALTER TABLE purchase_order ADD COLUMN status_note TEXT;
ALTER TABLE purchase_order ADD COLUMN status_at TEXT;

-- The collection as you own it: every item except those from a marked order. Read from this, write collection_item.
CREATE VIEW owned_item AS
SELECT ci.*
FROM collection_item ci
WHERE ci.source_order_line IS NULL
   OR NOT EXISTS (SELECT 1 FROM order_line l JOIN purchase_order o ON o.order_id = l.order_id
                  WHERE l.id = ci.source_order_line AND o.status IS NOT NULL);
