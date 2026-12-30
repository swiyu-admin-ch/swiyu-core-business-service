package ch.admin.bj.swiyu.core.business.modules.status.service;

import ch.admin.bj.swiyu.core.business.common.api.ApiObjectDto;
import ch.admin.bj.swiyu.core.business.common.api.CountLimitDto;
import ch.admin.bj.swiyu.core.business.common.api.utils.PageableUtils;
import ch.admin.bj.swiyu.core.business.common.audit.AuditMapper;
import ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher;
import ch.admin.bj.swiyu.core.business.common.audit.AuditSupport;
import ch.admin.bj.swiyu.core.business.common.audit.AuditTrigger;
import ch.admin.bj.swiyu.core.business.common.did.DidUtil;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessDataIntegrityViolationException;
import ch.admin.bj.swiyu.core.business.common.exceptions.ObjectCountLimitApiException;
import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceNotFoundException;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryCreationDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryLimitsDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryMetadataDto;
import ch.admin.bj.swiyu.core.business.modules.status.config.StatusListsLimitProperties;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntry;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntryRepository;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListJwtMetadata;
import ch.admin.bj.swiyu.core.business.modules.status.exceptions.StatusListDeletionFailedException;
import ch.admin.bj.swiyu.core.business.modules.status.exceptions.StatusListValidationFailedException;
import ch.admin.bj.swiyu.registry.status.service.StatusListRegistryService;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.text.ParseException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@AllArgsConstructor
@Service
public class StatusListEntryService {

    private static final String STATUS_LIST_ENTRY_NOT_FOUND_MESSAGE = "No such status list entry id is known.";

    private static final Map<String, String> STATUS_LIST_ENTRY_METADATA_SORT_FIELDS = Map.of(
        "statusRegistryEntryId",
        "statusRegistryEntryId",
        "businessEntityId",
        "businessEntityId",
        "uploadCount",
        "uploadCount",
        "createdAt",
        "auditMetadata.createdAt",
        "lastModifiedAt",
        "auditMetadata.lastModifiedAt"
    );

    private final StatusListEntryRepository statusListEntryRepository;
    private final StatusListRegistryService statusListRegistryService;
    private final StatusListValidator statusListValidator;
    private final StatusListsLimitProperties statusListsLimitProperties;
    private final AuditPublisher auditPublisher;
    private final BusinessPartnerService businessPartnerService;
    private final AuditSupport auditSupport;

    @Transactional(readOnly = true)
    public long count() {
        return statusListEntryRepository.count();
    }

    @Transactional(readOnly = true)
    public StatusListEntryLimitsDto getLimits(@Valid @NotNull UUID businessEntityId) {
        return new StatusListEntryLimitsDto(
            new CountLimitDto(
                ApiObjectDto.STATUSLIST_ENTRY,
                statusListEntryRepository.countByBusinessEntityId(businessEntityId),
                statusListsLimitProperties.defaultMaxCount()
            )
        );
    }

    @Transactional
    public StatusListEntryCreationDto createStatusListEntry(UUID businessEntityId) throws ObjectCountLimitApiException {
        businessPartnerService.validateBusinessPartnerExists(businessEntityId);
        var currentLimits = getLimits(businessEntityId); // NOSONAR invoking transactional method is fine here
        if (currentLimits.count().current() >= statusListsLimitProperties.defaultMaxCount()) {
            throw new ObjectCountLimitApiException(
                currentLimits.count().relatesTo().toString(),
                currentLimits.count().current()
            );
        }
        try {
            var registryEntry = statusListRegistryService.createDatastoreEntry();
            var savedEntity = statusListEntryRepository.saveAndFlush(
                new StatusListEntry(registryEntry.id(), businessEntityId)
            );
            auditCreated(savedEntity, businessEntityId);
            return StatusListEntryCreationDto.builder()
                .id(savedEntity.getStatusRegistryEntryId())
                .statusRegistryUrl(registryEntry.files().get("TokenStatusListJWT").readUri())
                .build();
        } catch (DataIntegrityViolationException e) {
            throw new BusinessDataIntegrityViolationException("Status list entry creation failed.", e);
        }
    }

    @Transactional
    public void updateStatusListEntry(UUID businessEntityId, UUID statusRegistryEntryId, String statusListVc) {
        var entry = statusListEntryRepository
            .findByBusinessEntityIdAndStatusRegistryEntryId(businessEntityId, statusRegistryEntryId)
            .orElseThrow(() -> new ResourceNotFoundException(STATUS_LIST_ENTRY_NOT_FOUND_MESSAGE));
        var metadata = statusListValidator.validateStatusListVc(entry, statusListVc);
        publish(entry, metadata, statusListVc, businessEntityId);
    }

    @Transactional
    public void updateStatusListEntryV2(UUID businessEntityId, UUID statusRegistryEntryId, String statusListVc) {
        var entry = statusListEntryRepository
            .findByBusinessEntityIdAndStatusRegistryEntryId(businessEntityId, statusRegistryEntryId)
            .orElseThrow(() -> new ResourceNotFoundException(STATUS_LIST_ENTRY_NOT_FOUND_MESSAGE));

        var metadata = statusListValidator.validateStatusListVcV2(entry, statusListVc);
        publish(entry, metadata, statusListVc, businessEntityId);
    }

    private void publish(
        StatusListEntry entry,
        StatusListJwtMetadata metadata,
        String statusListVc,
        UUID businessEntityId
    ) {
        recordUpload(entry, metadata);
        statusListRegistryService.publishStatusList(entry.getStatusRegistryEntryId(), statusListVc);
        auditChanged(entry, businessEntityId, statusListVc);
    }

    @Transactional(readOnly = true)
    public List<UUID> findStatusRegistryEntryIdsMissingMetadata() {
        return statusListEntryRepository.findStatusRegistryEntryIdsMissingMetadata();
    }

    @Transactional
    public boolean backfillStatusListEntryMetadata(UUID statusRegistryEntryId) {
        var entry = statusListEntryRepository.findById(statusRegistryEntryId).orElse(null);
        if (entry == null || entry.getUploadCount() <= 0) {
            return false;
        }
        var currentMetadata = entry.getCurrentStatusListJwtMetadata();
        if (
            currentMetadata != null &&
            currentMetadata.issuedAt() != null &&
            currentMetadata.issuerIdentifierEntryId() != null
        ) {
            return false;
        }
        return backfillStatusListEntryMetadata(entry);
    }

    private boolean backfillStatusListEntryMetadata(StatusListEntry entry) {
        var statusRegistryEntryId = entry.getStatusRegistryEntryId();
        var rawStatusListVc = statusListRegistryService.findStatusListVc(statusRegistryEntryId);
        if (rawStatusListVc.isEmpty() || rawStatusListVc.get().isBlank()) {
            log.warn(
                "No status list VC found in status registry for entry '{}', skipping metadata backfill.",
                statusRegistryEntryId
            );
            return false;
        }
        var statusListVc = rawStatusListVc.get();
        SignedJWT signedJwt;
        JWTClaimsSet claims;
        try {
            signedJwt = SignedJWT.parse(statusListVc);
            claims = signedJwt.getJWTClaimsSet();
        } catch (ParseException e) {
            logMetadataBackfillSkipped(statusRegistryEntryId, e.getMessage());
            return false;
        }
        var keyId = signedJwt.getHeader().getKeyID();
        boolean kidIsValidDid;
        try {
            kidIsValidDid = DidUtil.isValidDid(DidUtil.getDidFromKid(keyId));
        } catch (IllegalArgumentException e) {
            kidIsValidDid = false;
        }
        if (!kidIsValidDid) {
            log.warn(
                "Status list VC kid '{}' of entry '{}' is not a valid DID, skipping metadata backfill.",
                keyId,
                statusRegistryEntryId
            );
            return false;
        }
        try {
            var metadata = StatusListJwtMetadataParser.parse(signedJwt, claims);
            if (metadata.issuedAt() == null || metadata.issuerIdentifierEntryId() == null) {
                log.warn(
                    "Status list VC of entry '{}' has no complete metadata, skipping metadata backfill.",
                    statusRegistryEntryId
                );
                return false;
            }
            return (
                statusListEntryRepository.updateIssuedAtAndIssuerIdentifierEntryId(
                    statusRegistryEntryId,
                    metadata.issuedAt(),
                    metadata.issuerIdentifierEntryId()
                ) >
                0
            );
        } catch (StatusListValidationFailedException e) {
            logMetadataBackfillSkipped(statusRegistryEntryId, e.getAdditionalDetails());
            return false;
        }
    }

    private void logMetadataBackfillSkipped(UUID statusRegistryEntryId, Object reason) {
        log.warn(
            "Could not parse status list metadata for entry '{}', skipping metadata backfill: {}",
            statusRegistryEntryId,
            reason
        );
    }

    /**
     * Registry rows first, core rows second: the core entries are the only pointer into the registry DB,
     * so losing them first would orphan the registry data. Separate transaction managers, so the registry
     * delete commits on its own when it returns.
     */
    @Transactional
    public void hardDeleteByPartnerId(UUID businessEntityId, AuditTrigger trigger) {
        internalHardDeleteByPartnerId(businessEntityId, trigger);
    }

    @Transactional(readOnly = true)
    public StatusListEntryMetadataDto getStatusListEntryMetadata(UUID statusRegistryEntryId) {
        var entry = statusListEntryRepository
            .findById(statusRegistryEntryId)
            .orElseThrow(() -> new ResourceNotFoundException(STATUS_LIST_ENTRY_NOT_FOUND_MESSAGE));
        var registryMetadata = statusListRegistryService.findStatusListMetadata(statusRegistryEntryId).orElse(null);
        return StatusListEntryMapper.toStatusListEntryMetadataDto(entry, registryMetadata);
    }

    @Transactional(readOnly = true)
    public Page<StatusListEntryMetadataDto> getPagedStatusListEntryMetadata(Pageable pageable) {
        var page = statusListEntryRepository.findAll(
            PageableUtils.toDbPageableFromUserPageable(
                StatusListEntry.class,
                pageable,
                STATUS_LIST_ENTRY_METADATA_SORT_FIELDS
            )
        );
        var registryMetadata = statusListRegistryService.findStatusListMetadata(
            page.getContent().stream().map(StatusListEntry::getStatusRegistryEntryId).toList()
        );
        return page.map(entry ->
            StatusListEntryMapper.toStatusListEntryMetadataDto(
                entry,
                registryMetadata.get(entry.getStatusRegistryEntryId())
            )
        );
    }

    /**
     * Permanently deletes one status list entry (its stored metadata in core and the status list registry
     * entry) regardless of whether the status list was ever uploaded. Idempotent: an entry that no longer
     * exists counts as already deleted.
     */
    @Transactional
    public void hardDeleteStatusListEntry(UUID statusRegistryEntryId) {
        var entry = statusListEntryRepository.findById(statusRegistryEntryId);
        if (entry.isEmpty()) {
            log.info("Status list entry '{}' does not exist (anymore), nothing to delete", statusRegistryEntryId);
            return;
        }
        log.info("Hard deleting status list entry '{}'", statusRegistryEntryId);
        internalHardDeleteStatusList(entry.get(), auditSupport.getCurrentAuditTrigger());
    }

    /**
     * {@code null} if a previous, partially completed run already removed it.
     */
    private String statusListVcOf(StatusListEntry entry) {
        var statusListVc = statusListRegistryService.findStatusListVc(entry.getStatusRegistryEntryId());
        if (statusListVc.isEmpty()) {
            log.warn(
                "No status list found for entry '{}', auditing its deletion without the status list",
                entry.getStatusRegistryEntryId()
            );
        }
        return statusListVc.orElse(null);
    }

    private void auditDeleted(StatusListEntry entry, UUID businessEntityId, String statusListVc, AuditTrigger trigger) {
        auditPublisher.statusListEntryDeleted(
            entry.getStatusRegistryEntryId().toString(),
            String.valueOf(entry.getUploadCount()),
            businessEntityId.toString(),
            AuditMapper.toAuditJson(entry),
            statusListVc,
            trigger
        );
    }

    private void auditCreated(StatusListEntry entry, UUID businessEntityId) {
        auditPublisher.statusListEntryCreated(
            entry.getStatusRegistryEntryId().toString(),
            businessEntityId.toString(),
            AuditMapper.toAuditJson(entry)
        );
    }

    private void auditChanged(StatusListEntry entry, UUID businessEntityId, String statusListVc) {
        auditPublisher.statusListEntryChanged(
            entry.getStatusRegistryEntryId().toString(),
            String.valueOf(entry.getUploadCount()),
            businessEntityId.toString(),
            AuditMapper.toAuditJson(entry),
            statusListVc
        );
    }

    @Transactional(readOnly = true)
    public Page<StatusListEntryDto> getPagedByBusinessPartner(UUID businessEntityId, Pageable pageable) {
        return statusListEntryRepository
            .findAllByBusinessEntityId(
                businessEntityId,
                PageableUtils.toDbPageableFromUserPageable(StatusListEntryDto.class, StatusListEntry.class, pageable)
            )
            .map(StatusListEntryMapper::toStatusListEntryDto);
    }

    @Transactional
    public @NotNull List<@NotNull StatusListEntryDto> deleteAllUnusedStatusListOfBusinessPartnerBefore(
        @Valid UUID businessPartnerId,
        @Valid Instant createdAtMustBeBefore
    ) {
        var allToDelete =
            statusListEntryRepository.findAllByBusinessEntityIdAndUploadCountLessThanEqualAndAuditMetadataCreatedAtBefore(
                businessPartnerId,
                0,
                createdAtMustBeBefore
            );

        allToDelete.forEach(this::hardDeleteUnusedStatusList);
        log.info(
            "Identified {} unused status lists for business partner {} and deleted them. {}",
            allToDelete.size(),
            businessPartnerId,
            String.join(
                ", ",
                allToDelete
                    .stream()
                    .map(d -> d.getStatusRegistryEntryId().toString())
                    .toList()
            )
        );
        return allToDelete.stream().map(StatusListEntryMapper::toStatusListEntryDto).toList();
    }

    @Transactional
    public @NotNull List<@NotNull StatusListEntryDto> deleteAllUnusedStatusListBefore(Instant createdAtMustBeBefore) {
        var allToDelete = statusListEntryRepository.findAllByUploadCountLessThanEqualAndAuditMetadataCreatedAtBefore(
            0,
            createdAtMustBeBefore
        );

        allToDelete.forEach(this::hardDeleteUnusedStatusList);
        return allToDelete.stream().map(StatusListEntryMapper::toStatusListEntryDto).toList();
    }

    private void hardDeleteUnusedStatusList(StatusListEntry toDelete) {
        if (toDelete.getUploadCount() > 0) {
            throw new StatusListDeletionFailedException(
                "Status list is already in use. Upload count: %s".formatted(toDelete.getUploadCount())
            );
        }
        internalHardDeleteStatusList(toDelete, auditSupport.getCurrentAuditTrigger());
    }

    private void internalHardDeleteStatusList(StatusListEntry toDelete, AuditTrigger trigger) {
        log.info("Hard deleting {} status list entry.", toDelete.getStatusRegistryEntryId());
        auditDeleted(toDelete, toDelete.getBusinessEntityId(), statusListVcOf(toDelete), trigger);
        statusListRegistryService.hardDelete(List.of(toDelete.getStatusRegistryEntryId()));
        statusListEntryRepository.delete(toDelete);
    }

    private void internalHardDeleteByPartnerId(UUID businessEntityId, AuditTrigger trigger) {
        var entries = statusListEntryRepository.findAllByBusinessEntityId(businessEntityId);
        log.info("Hard deleting {} status list entries of business partner '{}'", entries.size(), businessEntityId);
        for (var entry : entries) {
            auditDeleted(entry, businessEntityId, statusListVcOf(entry), trigger);
        }
        statusListRegistryService.hardDelete(entries.stream().map(StatusListEntry::getStatusRegistryEntryId).toList());
        statusListEntryRepository.deleteAll(entries);
    }

    private void recordUpload(StatusListEntry entry, StatusListJwtMetadata metadata) {
        if (entry.getUploadCount() == 0) {
            entry.recordInitialUpload(metadata.issuedAt(), metadata.issuerIdentifierEntryId());
        } else {
            entry.recordSubsequentUpload(metadata.issuedAt());
        }
    }
}
