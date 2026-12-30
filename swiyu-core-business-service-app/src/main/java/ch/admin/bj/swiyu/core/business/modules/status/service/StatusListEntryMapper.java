package ch.admin.bj.swiyu.core.business.modules.status.service;

import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListDatastoreStatusDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryMetadataDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryRegistryMetadataDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryRegistryVcMetadataDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListJwtMetadataDto;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntry;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListJwtMetadata;
import ch.admin.bj.swiyu.registry.status.api.StatusListRegistryMetadataDto;
import ch.admin.bj.swiyu.registry.status.api.StatusListVcMetadataDto;
import lombok.experimental.UtilityClass;

@UtilityClass
public class StatusListEntryMapper {

    public static StatusListEntryDto toStatusListEntryDto(StatusListEntry statusListEntry) {
        return StatusListEntryDto.builder()
            .id(statusListEntry.getStatusRegistryEntryId())
            .updatedAt(statusListEntry.getAuditMetadata().getLastModifiedAt())
            .createdAt(statusListEntry.getAuditMetadata().getCreatedAt())
            .build();
    }

    public static StatusListEntryMetadataDto toStatusListEntryMetadataDto(
        StatusListEntry statusListEntry,
        StatusListRegistryMetadataDto registryMetadata
    ) {
        var auditMetadata = statusListEntry.getAuditMetadata();
        return new StatusListEntryMetadataDto(
            statusListEntry.getStatusRegistryEntryId(),
            statusListEntry.getBusinessEntityId(),
            statusListEntry.getUploadCount(),
            toStatusListJwtMetadataDto(statusListEntry.getCurrentStatusListJwtMetadata()),
            auditMetadata.getCreatedAt(),
            auditMetadata.getLastModifiedAt(),
            toStatusListEntryRegistryMetadataDto(registryMetadata)
        );
    }

    private static StatusListJwtMetadataDto toStatusListJwtMetadataDto(StatusListJwtMetadata metadata) {
        if (metadata == null) {
            return null;
        }
        return new StatusListJwtMetadataDto(metadata.issuedAt(), metadata.issuerIdentifierEntryId());
    }

    private static StatusListEntryRegistryMetadataDto toStatusListEntryRegistryMetadataDto(
        StatusListRegistryMetadataDto registryMetadata
    ) {
        if (registryMetadata == null) {
            return null;
        }
        return new StatusListEntryRegistryMetadataDto(
            registryMetadata.id(),
            registryMetadata.status() == null
                ? null
                : StatusListDatastoreStatusDto.valueOf(registryMetadata.status().name()),
            registryMetadata.createdAt(),
            registryMetadata.lastModifiedAt(),
            registryMetadata.vcs().stream().map(StatusListEntryMapper::toRegistryVcMetadataDto).toList()
        );
    }

    private static StatusListEntryRegistryVcMetadataDto toRegistryVcMetadataDto(StatusListVcMetadataDto vcMetadata) {
        return new StatusListEntryRegistryVcMetadataDto(
            vcMetadata.vcType(),
            vcMetadata.isConfigured(),
            vcMetadata.readUri(),
            vcMetadata.createdAt(),
            vcMetadata.lastModifiedAt()
        );
    }
}
