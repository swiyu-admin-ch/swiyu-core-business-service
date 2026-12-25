package ch.admin.bj.swiyu.core.business.modules.management.domain;

import ch.admin.bj.swiyu.core.business.common.domain.BusinessPartnerType;
import ch.admin.bj.swiyu.core.business.common.email.ExpiringPartnerIdentity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface BusinessPartnerRepository extends JpaRepository<BusinessEntity, UUID> {
    long countByType(BusinessPartnerType type);

    /** Only the provisioned flag: the active-partner guard asks on every write. */
    @Query("SELECT b.provisioned FROM BusinessEntity b WHERE b.id = :id")
    Optional<Boolean> findProvisionedById(@Param("id") UUID id);

    /**
     * Fetches the {@link BusinessPartnerIdentity} in the same query - it is loaded eagerly and would
     * otherwise cost one extra select per partner on the page.
     */
    @Override
    @EntityGraph(attributePaths = "businessPartnerIdentity")
    Page<BusinessEntity> findAll(Pageable pageable);

    /**
     * See {@link #findAll(Pageable)} for the entity graph.
     */
    @EntityGraph(attributePaths = "businessPartnerIdentity")
    Page<BusinessEntity> findAllByIdIn(List<UUID> ids, Pageable pageable);

    /**
     * All partner ids, paged and stably ordered - for whole-base scans that only need the id,
     * without pulling every entity into the Hibernate first-level cache (EID-6988 sync-all).
     */
    @Query("SELECT b.id FROM BusinessEntity b ORDER BY b.id")
    Page<UUID> findAllIds(Pageable pageable);

    /**
     * Partners that never became active and were created before the cutoff. Partners locked against hard delete are
     * left out: removing them would fail on every run.
     */
    @Query(
        """
        SELECT b.id
        FROM BusinessEntity b
        WHERE b.provisioned = false
          AND b.hardDeleteAllowed = true
          AND b.auditMetadata.createdAt <= :cutoff
        ORDER BY b.id
        """
    )
    List<UUID> findUnprovisionedIdsCreatedBefore(@Param("cutoff") Instant cutoff);

    /**
     * Partners whose active Trust Identity expires inside the given window, ordered so that paging is
     * stable while the job walks the pages.
     *
     * <p>A window rather than an exact day: the job runs once a night, and a night it does not run -
     * deployment, outage, a pod that was down - would otherwise drop that day's reminders for good.
     * Re-sending is prevented by the idempotence id, not by the query being narrow.
     * <p>Suspended partners are excluded as they get no trust-expiry reminders.
     */
    @Query(
        """
        SELECT new ch.admin.bj.swiyu.core.business.common.email.ExpiringPartnerIdentity(
            b.id, b.businessPartnerIdentity.validUntil)
        FROM BusinessEntity b
        WHERE b.businessPartnerIdentity.status = 'ACTIVE'
          AND b.businessPartnerIdentity.validUntil > :windowStart
          AND b.businessPartnerIdentity.validUntil <= :windowEnd
        ORDER BY b.id
        """
    )
    Page<ExpiringPartnerIdentity> findIdentitiesExpiringBetween(
        @Param("windowStart") Instant windowStart,
        @Param("windowEnd") Instant windowEnd,
        Pageable pageable
    );
}
