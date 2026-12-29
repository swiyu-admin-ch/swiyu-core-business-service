package ch.admin.bj.swiyu.core.business.modules.status.domain;

import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface StatusListEntryRepository extends JpaRepository<StatusListEntry, UUID> {
    Optional<StatusListEntry> findByBusinessEntityIdAndStatusRegistryEntryId(
        UUID businessEntityId,
        UUID statusRegistryEntryId
    );

    Page<StatusListEntry> findAllByBusinessEntityId(UUID businessEntityId, Pageable pageable);

    List<StatusListEntry> findAllByBusinessEntityId(UUID businessEntityId);

    long countByBusinessEntityId(UUID businessEntityId);

    List<StatusListEntry> findAllByUploadCountLessThanEqualAndAuditMetadataCreatedAtBefore(
        int uploadCount,
        Instant createdAt
    );

    List<StatusListEntry> findAllByBusinessEntityIdAndUploadCountLessThanEqualAndAuditMetadataCreatedAtBefore(
        @Valid UUID businessPartnerId,
        int uploadCount,
        Instant createdAt
    );

    @Query(
        """
        SELECT e.statusRegistryEntryId
        FROM StatusListEntry e
        WHERE e.uploadCount > 0
          AND (e.currentStatusListJwtMetadata.issuedAt IS NULL OR e.currentStatusListJwtMetadata.issuerIdentifierEntryId IS NULL)
        ORDER BY e.statusRegistryEntryId
        """
    )
    List<UUID> findStatusRegistryEntryIdsMissingMetadata();

    @Modifying(clearAutomatically = true)
    @Query(
        """
        UPDATE StatusListEntry e
        SET e.currentStatusListJwtMetadata.issuedAt = :issuedAt,
            e.currentStatusListJwtMetadata.issuerIdentifierEntryId = :issuerIdentifierEntryId
        WHERE e.statusRegistryEntryId = :statusRegistryEntryId
        """
    )
    int updateIssuedAtAndIssuerIdentifierEntryId(
        @Param("statusRegistryEntryId") UUID statusRegistryEntryId,
        @Param("issuedAt") Instant issuedAt,
        @Param("issuerIdentifierEntryId") UUID issuerIdentifierEntryId
    );
}
