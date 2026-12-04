-- Existing partners were all created active, so they start provisioned.
ALTER TABLE business_entity
    ADD COLUMN provisioned BOOLEAN;
UPDATE business_entity
SET provisioned = TRUE;
ALTER TABLE business_entity
    ALTER COLUMN provisioned SET NOT NULL;

-- "order" is a reserved word in SQL and always needs the quotes.
CREATE TABLE "order"
(
    id                             UUID         NOT NULL,
    business_partner_id            UUID         NOT NULL,
    product_type                   VARCHAR(64)  NOT NULL,
    status                         VARCHAR(32)  NOT NULL,
    payment_not_required_reason    VARCHAR(32),
    trust_onboarding_submission_id UUID,
    paid                           BOOLEAN      NOT NULL,
    expired_at                     TIMESTAMP WITHOUT TIME ZONE,
    provisioned_at                 TIMESTAMP WITHOUT TIME ZONE,
    version                        BIGINT       NOT NULL,
    last_modified_at               TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    last_modified_by               VARCHAR(255) NOT NULL,
    created_at                     TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    created_by                     VARCHAR(255) NOT NULL,
    CONSTRAINT order_id_pk PRIMARY KEY (id),
    CONSTRAINT order_business_partner_id_fk
        FOREIGN KEY (business_partner_id) REFERENCES business_entity (id)
);

CREATE INDEX idx_order__business_partner_id
    ON "order" (business_partner_id);

-- At most one open (PAYMENT_REQUIRED) order per business partner and product type.
CREATE UNIQUE INDEX order_bp_id_product_type_payment_required_key
    ON "order" (business_partner_id, product_type) WHERE status = 'PAYMENT_REQUIRED';
