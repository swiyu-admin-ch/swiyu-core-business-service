package ch.admin.bj.swiyu.core.business.modules.status.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.time.Instant;
import java.util.UUID;

/**
 * Value object holding the status list JWT metadata read from an uploaded status list JWT: the issuance time
 * ({@code iat}) and the issuer identifier-entry UUID derived from the JWT header {@code kid}.
 * <p>
 * Stored on {@link StatusListEntry} on the first accepted upload. It lets subsequent uploads be validated without
 * loading the previously stored status list when the status write optimization feature toggle is enabled, and it is
 * filled from the stored status registry VC by the metadata backfill job for entries uploaded before this metadata
 * existed.
 */
@Embeddable
public record StatusListJwtMetadata(
    @Column(name = "issued_at") Instant issuedAt,
    @Column(name = "issuer_identifier_entry_id") UUID issuerIdentifierEntryId
) {}
