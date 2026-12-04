-- Every payment now pays for an order. Payments from before have none and are deleted:
-- payment was never in productive use, so nothing relies on their history.
DELETE FROM payment;

ALTER TABLE payment
    ADD COLUMN order_id UUID NOT NULL;

ALTER TABLE payment
    ADD CONSTRAINT payment_order_id_fk
        FOREIGN KEY (order_id) REFERENCES "order" (id);

ALTER TABLE payment
    ADD CONSTRAINT payment_business_partner_id_fk
        FOREIGN KEY (business_partner_id) REFERENCES business_entity (id);

CREATE INDEX idx_payment__order_id
    ON payment (order_id);
