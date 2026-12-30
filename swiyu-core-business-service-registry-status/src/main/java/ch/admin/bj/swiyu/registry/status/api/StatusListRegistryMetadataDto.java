/*
 * SPDX-FileCopyrightText: 2025 Swiss Confederation
 *
 * SPDX-License-Identifier: MIT
 */

package ch.admin.bj.swiyu.registry.status.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Schema(name = "StatusListRegistryMetadata", description = "Metadata of a status list in the status registry.")
public record StatusListRegistryMetadataDto(
    @Schema(
        description = "Id of the datastore entry in the status registry.",
        example = "18fa7c77-9dd1-4e20-a147-fb1bec146085"
    )
    UUID id,
    @Schema(description = "Status of the datastore entry in the status registry.", example = "ACTIVE")
    DatastoreStatusDto status,
    @Schema(description = "Creation time of the datastore entry.", example = "2024-10-29T09:35:16.809924Z")
    Instant createdAt,
    @Schema(description = "Last modification time of the datastore entry.", example = "2024-10-29T09:35:16.809924Z")
    Instant lastModifiedAt,
    @Schema(description = "Metadata per VC type, including a not-configured entry for missing types.")
    List<StatusListVcMetadataDto> vcs
) {}
