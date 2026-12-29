ALTER TABLE status_list_entry
    ADD COLUMN issued_at TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE status_list_entry
    ADD COLUMN issuer_identifier_entry_id UUID;

ALTER TABLE status_list_entry
    ADD CONSTRAINT status_list_entry_issuer_identifier_entry_id_fk
        FOREIGN KEY (issuer_identifier_entry_id) REFERENCES identifier_entry (id);

CREATE INDEX idx_status_list_entry__issuer_identifier_entry_id
    ON status_list_entry (issuer_identifier_entry_id);
