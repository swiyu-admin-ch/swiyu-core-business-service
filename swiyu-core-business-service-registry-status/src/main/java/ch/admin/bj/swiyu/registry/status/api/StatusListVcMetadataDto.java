/*
 * SPDX-FileCopyrightText: 2025 Swiss Confederation
 *
 * SPDX-License-Identifier: MIT
 */

package ch.admin.bj.swiyu.registry.status.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(name = "StatusListVcMetadata", description = "Metadata of a status list VC entity in the status registry.")
public record StatusListVcMetadataDto(
    @Schema(description = "VC type of the status list.", example = "TokenStatusListJWT") String vcType,
    @Schema(description = "Whether the VC entity is configured for this VC type.", example = "true")
    Boolean isConfigured,
    @Schema(
        description = "URI where the status list can be read.",
        example = "https://status-registry.admin.ch/api/v1/statuslist/18fa7c77-9dd1-4e20-a147-fb1bec146085.jwt"
    )
    String readUri,
    @Schema(
        nullable = true,
        example = "2024-10-29T09:35:16.809924Z",
        description = "Creation time of the VC entity, null when the VC is not configured yet."
    )
    Instant createdAt,
    @Schema(
        nullable = true,
        example = "2024-10-29T09:35:16.809924Z",
        description = "Last modification time of the VC entity, null when the VC is not configured yet."
    )
    Instant lastModifiedAt
) {}
