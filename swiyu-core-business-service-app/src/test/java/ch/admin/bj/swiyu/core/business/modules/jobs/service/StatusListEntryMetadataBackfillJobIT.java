package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerDefault;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.DID_ENTRY_ID_FROM_ISSUER_A;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.VALID_STATUS_LIST_ISSUER_A_DID;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.VALID_STATUS_LIST_ISSUER_A_KID;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.VALID_STATUS_LIST_VC_FROM_ISSUER_A;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.VALID_STATUS_LIST_VC_FROM_ISSUER_B;
import static org.assertj.core.api.Assertions.assertThat;

import ch.admin.bj.swiyu.core.business.modules.identifier.domain.IdentifierEntry;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntry;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListJwtMetadata;
import ch.admin.bj.swiyu.core.business.modules.status.service.StatusListEntryService;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.WithExtendedJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.registry.status.domain.StatusListDatastoreEntityRepository;
import ch.admin.bj.swiyu.registry.status.domain.VcEntity;
import ch.admin.bj.swiyu.registry.status.domain.VcEntityRepository;
import ch.admin.bj.swiyu.registry.status.domain.VcType;
import ch.admin.bj.swiyu.registry.status.service.StatusListRegistryService;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("test")
@SpringBootTest
@WithAllTestContainerInitializers
@WithExtendedJeapAuthenticationToken
class StatusListEntryMetadataBackfillJobIT {

    private static final Instant LEGACY_TIMESTAMP = Instant.parse("2025-01-01T00:00:00Z");
    private static final Instant EXPECTED_ISSUED_AT = Instant.ofEpochSecond(1747392354L);

    @Autowired
    StatusListEntryMetadataBackfillJob job;

    @Autowired
    TestRepositories repos;

    @Autowired
    StatusListRegistryService statusListRegistryService;

    @Autowired
    StatusListDatastoreEntityRepository statusListDatastoreEntityRepository;

    @Autowired
    VcEntityRepository vcEntityRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    @Qualifier("statusRegistryDataSource")
    DataSource statusRegistryDataSource;

    private static String jwt(String kid, String issuer) {
        var header = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(("{\"alg\":\"ES256\",\"kid\":\"" + kid + "\"}").getBytes(StandardCharsets.UTF_8));
        var payload = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(("{\"iss\":\"" + issuer + "\",\"iat\":1747392354}").getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".c2ln";
    }

    @BeforeEach
    void setUp() {
        repos.truncateTables();
    }

    @Test
    void backfillsAllMissingMetadataWithoutChangingUploadCountOrAuditFields() {
        // GIVEN three uploaded legacy entries without metadata
        var partnerId = repos.businessPartner.saveAndFlush(businessPartnerDefault()).getId();
        seedIssuerIdentifierEntry(partnerId);
        var entries = new ArrayList<StatusListEntry>();
        for (var i = 0; i < 3; i++) {
            var statusRegistryEntryId = statusListRegistryService.createDatastoreEntry().id();
            statusListRegistryService.publishStatusList(statusRegistryEntryId, VALID_STATUS_LIST_VC_FROM_ISSUER_A);
            entries.add(createLegacyEntry(partnerId, statusRegistryEntryId, 3, null));
        }
        var auditBefore = entries.stream().map(this::auditOf).toList();

        // WHEN
        job.backfillStatusListEntryMetadata();

        // THEN metadata is stored, upload count and audit fields are untouched
        for (var i = 0; i < entries.size(); i++) {
            var reloaded = repos.statusListEntry.findById(entries.get(i).getStatusRegistryEntryId()).orElseThrow();
            assertValidEntryBackfilled(reloaded);
            assertThat(reloaded.getUploadCount()).isEqualTo(3);
            assertThat(auditOf(reloaded)).isEqualTo(auditBefore.get(i));
        }

        // WHEN run again, THEN no-op
        job.backfillStatusListEntryMetadata();
        for (var i = 0; i < entries.size(); i++) {
            var reloaded = repos.statusListEntry.findById(entries.get(i).getStatusRegistryEntryId()).orElseThrow();
            assertValidEntryBackfilled(reloaded);
            assertThat(reloaded.getUploadCount()).isEqualTo(3);
            assertThat(auditOf(reloaded)).isEqualTo(auditBefore.get(i));
        }
    }

    @Test
    void skipsFailingAndUnparseableEntriesAndContinues() {
        // GIVEN fixed IDs so the FK-failing entry is selected before the valid entry
        var partnerId = repos.businessPartner.saveAndFlush(businessPartnerDefault()).getId();
        seedIssuerIdentifierEntry(partnerId);

        var fkFailingId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        createStatusRegistryEntryWithId(fkFailingId);
        statusListRegistryService.publishStatusList(fkFailingId, VALID_STATUS_LIST_VC_FROM_ISSUER_B);
        var fkFailingEntry = createLegacyEntry(partnerId, fkFailingId, 1, null);

        var missingId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        createStatusRegistryEntryWithId(missingId);
        var missingEntry = createLegacyEntry(partnerId, missingId, 1, null);

        var unparseableId = UUID.fromString("00000000-0000-0000-0000-000000000003");
        createStatusRegistryEntryWithId(unparseableId);
        var unparseableBase = statusListDatastoreEntityRepository.findById(unparseableId).orElseThrow();
        vcEntityRepository.saveAndFlush(
            new VcEntity(
                unparseableBase,
                VcType.TokenStatusListJWT,
                "not-a-jwt",
                "{}",
                "TEST.DATAURL/" + unparseableId + ".jwt"
            )
        );
        var unparseableEntry = createLegacyEntry(partnerId, unparseableId, 1, null);

        var validId = UUID.fromString("00000000-0000-0000-0000-000000000004");
        createStatusRegistryEntryWithId(validId);
        statusListRegistryService.publishStatusList(validId, VALID_STATUS_LIST_VC_FROM_ISSUER_A);
        var validEntry = createLegacyEntry(partnerId, validId, 1, null);

        var unusedId = UUID.fromString("00000000-0000-0000-0000-000000000005");
        createStatusRegistryEntryWithId(unusedId);
        statusListRegistryService.publishStatusList(unusedId, VALID_STATUS_LIST_VC_FROM_ISSUER_A);
        var unusedEntry = createLegacyEntry(partnerId, unusedId, 0, null);

        // WHEN
        job.backfillStatusListEntryMetadata();

        // THEN the valid entry is backfilled after the failing entries and the remaining entries are left untouched
        assertValidEntryBackfilled(validEntry);
        assertRegistryEntriesStillPresent(validEntry);
        assertUnchanged(missingEntry);
        assertRegistryEntryStillPresentWithoutVc(missingEntry);
        assertUnchanged(unparseableEntry);
        assertRegistryEntriesStillPresent(unparseableEntry);
        assertUnchanged(fkFailingEntry);
        assertRegistryEntriesStillPresent(fkFailingEntry);
        assertUnchanged(unusedEntry);
        assertRegistryEntriesStillPresent(unusedEntry);

        // WHEN the job runs again, THEN only the still-failing entries are retried and the valid entry stays unchanged
        job.backfillStatusListEntryMetadata();
        assertValidEntryBackfilled(validEntry);
        assertUnchanged(missingEntry);
        assertRegistryEntryStillPresentWithoutVc(missingEntry);
        assertUnchanged(unparseableEntry);
        assertRegistryEntriesStillPresent(unparseableEntry);
        assertUnchanged(fkFailingEntry);
        assertRegistryEntriesStillPresent(fkFailingEntry);
        assertUnchanged(unusedEntry);
        assertRegistryEntriesStillPresent(unusedEntry);
    }

    @Test
    void skipsEntryWhoseKidCannotBeConvertedToDidWithoutLoggingIssuer() {
        // GIVEN an entry whose stored status list has a kid that cannot be converted to a DID
        var partnerId = repos.businessPartner.saveAndFlush(businessPartnerDefault()).getId();
        seedIssuerIdentifierEntry(partnerId);
        var invalidKidId = UUID.fromString("00000000-0000-0000-0000-000000000007");
        createStatusRegistryEntryWithId(invalidKidId);
        storeStatusListVc(invalidKidId, jwt("not-a-did", VALID_STATUS_LIST_ISSUER_A_DID));
        var invalidKidEntry = createLegacyEntry(partnerId, invalidKidId, 1, null);

        var logger = (Logger) LoggerFactory.getLogger(StatusListEntryService.class);
        var logAppender = new ListAppender<ILoggingEvent>();
        logAppender.start();
        logger.addAppender(logAppender);
        try {
            // WHEN
            job.backfillStatusListEntryMetadata();
        } finally {
            logger.detachAppender(logAppender);
        }

        // THEN the entry is skipped and the WARN names the kid and the entry, not the issuer claim
        assertUnchanged(invalidKidEntry);
        assertRegistryEntriesStillPresent(invalidKidEntry);
        assertThat(logAppender.list)
            .filteredOn(event -> event.getLevel() == Level.WARN)
            .extracting(ILoggingEvent::getFormattedMessage)
            .anySatisfy(message ->
                assertThat(message)
                    .contains(invalidKidId.toString())
                    .contains("not-a-did")
                    .contains("skipping metadata backfill")
                    .doesNotContain(VALID_STATUS_LIST_ISSUER_A_DID)
            );
    }

    @Test
    void backfillsEntryWhoseIssuerClaimIsNotADidWhenKidIsValid() {
        // GIVEN a stored status list with a valid kid and a non-DID issuer claim
        var partnerId = repos.businessPartner.saveAndFlush(businessPartnerDefault()).getId();
        seedIssuerIdentifierEntry(partnerId);
        var nonDidIssuerId = UUID.fromString("00000000-0000-0000-0000-000000000008");
        createStatusRegistryEntryWithId(nonDidIssuerId);
        storeStatusListVc(nonDidIssuerId, jwt(VALID_STATUS_LIST_ISSUER_A_KID, "not-a-did"));
        var entry = createLegacyEntry(partnerId, nonDidIssuerId, 1, null);

        // WHEN
        job.backfillStatusListEntryMetadata();

        // THEN the entry is backfilled from the kid, proving the issuer claim is not validated
        assertValidEntryBackfilled(entry);
        assertRegistryEntriesStillPresent(entry);
    }

    @Test
    void logsValidationDetailsWhenStatusListMetadataCannotBeParsed() {
        // GIVEN an entry whose stored status list has a supported DID without an identifier-entry UUID
        var partnerId = repos.businessPartner.saveAndFlush(businessPartnerDefault()).getId();
        seedIssuerIdentifierEntry(partnerId);
        var invalidStatusRegistryEntryId = UUID.fromString("00000000-0000-0000-0000-000000000006");
        createStatusRegistryEntryWithId(invalidStatusRegistryEntryId);
        storeStatusListVc(
            invalidStatusRegistryEntryId,
            jwt("did:webvh:QmTest:example.com#assert-key-01", VALID_STATUS_LIST_ISSUER_A_DID)
        );
        var invalidKidEntry = createLegacyEntry(partnerId, invalidStatusRegistryEntryId, 1, null);

        var logger = (Logger) LoggerFactory.getLogger(StatusListEntryService.class);
        var logAppender = new ListAppender<ILoggingEvent>();
        logAppender.start();
        logger.addAppender(logAppender);
        try {
            // WHEN
            job.backfillStatusListEntryMetadata();
        } finally {
            logger.detachAppender(logAppender);
        }

        // THEN the entry is skipped and the WARN carries the validation exception's additional details
        assertUnchanged(invalidKidEntry);
        assertRegistryEntriesStillPresent(invalidKidEntry);
        assertThat(logAppender.list)
            .filteredOn(event -> event.getLevel() == Level.WARN)
            .extracting(ILoggingEvent::getFormattedMessage)
            .anySatisfy(message ->
                assertThat(message)
                    .contains(invalidStatusRegistryEntryId.toString())
                    .contains("Statuslist VC issuer is not a valid business partner.")
            );
    }

    private void assertValidEntryBackfilled(StatusListEntry entry) {
        var reloaded = repos.statusListEntry.findById(entry.getStatusRegistryEntryId()).orElseThrow();
        assertThat(reloaded.getCurrentStatusListJwtMetadata()).isEqualTo(
            new StatusListJwtMetadata(EXPECTED_ISSUED_AT, DID_ENTRY_ID_FROM_ISSUER_A)
        );
    }

    private void assertUnchanged(StatusListEntry entry) {
        var metadata = repos.statusListEntry
            .findById(entry.getStatusRegistryEntryId())
            .orElseThrow()
            .getCurrentStatusListJwtMetadata();
        if (metadata != null) {
            assertThat(metadata.issuedAt()).isNull();
            assertThat(metadata.issuerIdentifierEntryId()).isNull();
        }
    }

    private void assertRegistryEntriesStillPresent(StatusListEntry entry) {
        var id = entry.getStatusRegistryEntryId();
        assertThat(statusListDatastoreEntityRepository.findById(id)).isPresent();
        assertThat(vcEntityRepository.findByBase_Id(id)).isNotEmpty();
    }

    private void assertRegistryEntryStillPresentWithoutVc(StatusListEntry entry) {
        var id = entry.getStatusRegistryEntryId();
        assertThat(statusListDatastoreEntityRepository.findById(id)).isPresent();
        assertThat(vcEntityRepository.findByBase_Id(id)).isEmpty();
    }

    private void storeStatusListVc(UUID statusRegistryEntryId, String rawVc) {
        var base = statusListDatastoreEntityRepository.findById(statusRegistryEntryId).orElseThrow();
        vcEntityRepository.saveAndFlush(
            new VcEntity(base, VcType.TokenStatusListJWT, rawVc, "{}", "TEST.DATAURL/" + statusRegistryEntryId + ".jwt")
        );
    }

    private void createStatusRegistryEntryWithId(UUID statusRegistryEntryId) {
        new JdbcTemplate(statusRegistryDataSource).update(
            """
            INSERT INTO datastore_entity (id, status, created_by, created_at, last_modified_by, last_modified_at)
            VALUES (?, 'SETUP', 'test', CURRENT_TIMESTAMP, 'test', CURRENT_TIMESTAMP)
            ON CONFLICT (id) DO NOTHING
            """,
            statusRegistryEntryId
        );
    }

    private void seedIssuerIdentifierEntry(UUID partnerId) {
        repos.identifierEntry.saveAndFlush(new IdentifierEntry(DID_ENTRY_ID_FROM_ISSUER_A, partnerId));
    }

    private StatusListEntry createLegacyEntry(
        UUID partnerId,
        UUID statusRegistryEntryId,
        int uploadCount,
        Instant issuedAt
    ) {
        var entry = repos.statusListEntry.saveAndFlush(new StatusListEntry(statusRegistryEntryId, partnerId));
        var legacyTimestamp = LocalDateTime.ofInstant(LEGACY_TIMESTAMP, ZoneOffset.UTC);
        jdbcTemplate.update(
            """
            UPDATE status_list_entry
            SET upload_count = ?,
                issued_at = ?,
                issuer_identifier_entry_id = NULL,
                created_at = ?,
                last_modified_at = ?,
                created_by = 'legacy',
                last_modified_by = 'legacy'
            WHERE status_registry_entry_id = ?
            """,
            uploadCount,
            issuedAt == null ? null : LocalDateTime.ofInstant(issuedAt, ZoneOffset.UTC),
            legacyTimestamp,
            legacyTimestamp,
            statusRegistryEntryId
        );
        return repos.statusListEntry.findById(entry.getStatusRegistryEntryId()).orElseThrow();
    }

    private AuditSnapshot auditOf(StatusListEntry entry) {
        return new AuditSnapshot(
            entry.getAuditMetadata().getCreatedAt(),
            entry.getAuditMetadata().getLastModifiedAt(),
            entry.getAuditMetadata().getCreatedBy(),
            entry.getAuditMetadata().getLastModifiedBy()
        );
    }

    private record AuditSnapshot(Instant createdAt, Instant lastModifiedAt, String createdBy, String lastModifiedBy) {}
}
