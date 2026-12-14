-- Match OrderPredicates.isOpen(): free, settled orders still block until delivery.
DROP INDEX order_bp_id_product_type_payment_required_key;
CREATE UNIQUE INDEX order_bp_product_open_key
    ON "order" (business_partner_id, product_type)
    WHERE status = 'PAYMENT_REQUIRED'
       OR (status = 'SETTLED' AND provisioned_at IS NULL AND product_type <> 'TRUST_REGISTRATION');

-- A trust submission keeps its order, including after settlement and delivery.
CREATE UNIQUE INDEX order_submission_not_expired_key
    ON "order" (trust_onboarding_submission_id)
    WHERE status <> 'EXPIRED';
