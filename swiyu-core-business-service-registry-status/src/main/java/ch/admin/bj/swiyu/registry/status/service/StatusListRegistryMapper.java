/*
 * SPDX-FileCopyrightText: 2025 Swiss Confederation
 *
 * SPDX-License-Identifier: MIT
 */

package ch.admin.bj.swiyu.registry.status.service;

import ch.admin.bj.swiyu.registry.status.api.DatastoreEntityResponseDto;
import ch.admin.bj.swiyu.registry.status.api.DatastoreStatusDto;
import ch.admin.bj.swiyu.registry.status.api.StatusListRegistryMetadataDto;
import ch.admin.bj.swiyu.registry.status.api.StatusListVcMetadataDto;
import ch.admin.bj.swiyu.registry.status.api.VcEntityResponseDto;
import ch.admin.bj.swiyu.registry.status.domain.DatastoreStatus;
import ch.admin.bj.swiyu.registry.status.domain.StatusListDatastoreEntity;
import ch.admin.bj.swiyu.registry.status.domain.VcEntity;
import ch.admin.bj.swiyu.registry.status.domain.VcType;
import java.util.List;
import java.util.Map;
import lombok.experimental.UtilityClass;

@UtilityClass
public class StatusListRegistryMapper {

    public static DatastoreEntityResponseDto toDatastoreEntityResponseDto(
        StatusListDatastoreEntity entity,
        Map<String, VcEntityResponseDto> files
    ) {
        return new DatastoreEntityResponseDto(entity.getId(), toDatastoreStatusDto(entity.getStatus()), files);
    }

    public static VcEntityResponseDto toVcEntityResponseDto(VcEntity entity) {
        return new VcEntityResponseDto(entity.getRawVc() != null, entity.getReadUri());
    }

    public static VcEntityResponseDto toNotConfiguredVcEntityResponseDto(String readUri) {
        return new VcEntityResponseDto(false, readUri);
    }

    public static StatusListRegistryMetadataDto toStatusListRegistryMetadataDto(
        StatusListDatastoreEntity entity,
        List<StatusListVcMetadataDto> vcs
    ) {
        var auditMetadata = entity.getAuditMetadata();
        return new StatusListRegistryMetadataDto(
            entity.getId(),
            toDatastoreStatusDto(entity.getStatus()),
            auditMetadata.getCreatedAt(),
            auditMetadata.getLastModifiedAt(),
            vcs
        );
    }

    public static StatusListVcMetadataDto toStatusListVcMetadataDto(VcEntity entity) {
        var auditMetadata = entity.getAuditMetadata();
        return new StatusListVcMetadataDto(
            entity.getVcType() == null ? null : entity.getVcType().name(),
            entity.getRawVc() != null,
            entity.getReadUri(),
            auditMetadata.getCreatedAt(),
            auditMetadata.getLastModifiedAt()
        );
    }

    public static StatusListVcMetadataDto toNotConfiguredVcMetadataDto(VcType vcType, String readUri) {
        return new StatusListVcMetadataDto(vcType.name(), false, readUri, null, null);
    }

    private static DatastoreStatusDto toDatastoreStatusDto(DatastoreStatus source) {
        if (source == null) {
            return null;
        }
        return switch (source) {
            case ACTIVE -> DatastoreStatusDto.ACTIVE;
            case DEACTIVATED -> DatastoreStatusDto.DEACTIVATED;
            case DISABLED -> DatastoreStatusDto.DISABLED;
            case SETUP -> DatastoreStatusDto.SETUP;
        };
    }
}
