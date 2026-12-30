package ch.admin.bj.swiyu.core.business.modules.status.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(name = "StatusListEntryMetadata")
public record StatusListEntryMetadataDto(
    @Schema(
        description = "Id of the status list entry in the status registry.",
        example = "18fa7c77-9dd1-4e20-a147-fb1bec146085"
    )
    UUID statusRegistryEntryId,
    @Schema(
        description = "Id of the business partner owning the status list.",
        example = "8432e1f3-8119-4fb9-a879-190ab2cb9deb"
    )
    UUID businessEntityId,
    @Schema(description = "Number of status list uploads recorded for this entry.", example = "2") int uploadCount,
    @Schema(description = "Stored metadata of the uploaded status list JWT, null if never uploaded.", nullable = true)
    StatusListJwtMetadataDto currentStatusListJwtMetadata,
    @Schema(description = "Creation time of the status list entry.", example = "2024-10-29T09:35:16.809924Z")
    Instant createdAt,
    @Schema(description = "Last modification time of the status list entry.", example = "2024-10-29T09:35:16.809924Z")
    Instant lastModifiedAt,
    @Schema(
        description = "Metadata of the status list in the status registry, null if no registry entry exists.",
        nullable = true
    )
    StatusListEntryRegistryMetadataDto registry
) {}
