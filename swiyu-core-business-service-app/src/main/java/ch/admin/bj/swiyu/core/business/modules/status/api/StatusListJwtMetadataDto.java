package ch.admin.bj.swiyu.core.business.modules.status.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(name = "StatusListJwtMetadata")
public record StatusListJwtMetadataDto(
    @Schema(
        description = "Issuance time (`iat`) of the uploaded status list JWT.",
        example = "2024-10-29T09:35:16Z",
        nullable = true
    )
    Instant issuedAt,
    @Schema(
        description = "Identifier entry UUID of the issuer derived from the JWT header `kid`.",
        example = "1abc96db-2ade-4b6c-baaf-b4f461cdabed",
        nullable = true
    )
    UUID issuerIdentifierEntryId
) {}
