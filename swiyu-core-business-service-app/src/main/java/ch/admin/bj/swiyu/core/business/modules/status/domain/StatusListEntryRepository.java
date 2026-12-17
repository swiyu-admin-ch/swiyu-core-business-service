package ch.admin.bj.swiyu.core.business.modules.status.domain;

import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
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
}
