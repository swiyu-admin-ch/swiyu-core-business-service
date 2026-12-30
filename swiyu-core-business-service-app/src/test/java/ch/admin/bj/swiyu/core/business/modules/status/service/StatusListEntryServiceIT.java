package ch.admin.bj.swiyu.core.business.modules.status.service;

import static ch.admin.bj.swiyu.core.business.common.audit.AuditEventDataKey.BUSINESS_PARTNER_ID;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerDefault;
import static ch.admin.bj.swiyu.core.business.test.IdentifierTestData.identifierEntry_Initialized;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatException;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import ch.admin.bit.jeap.audit.record.create.AuditEventType;
import ch.admin.bit.jeap.audit.record.create.AuditUser;
import ch.admin.bit.jeap.audit.record.create.CreateAuditRecordCommand;
import ch.admin.bit.jeap.messaging.kafka.interceptor.JeapKafkaMessageCallback;
import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.DeferredMessageSender;
import ch.admin.bj.swiyu.core.business.common.audit.AuditSupport;
import ch.admin.bj.swiyu.core.business.common.audit.AuditUseCase;
import ch.admin.bj.swiyu.core.business.common.config.JsonSchemaConfig;
import ch.admin.bj.swiyu.core.business.common.did.CryptoIntegrityValidator;
import ch.admin.bj.swiyu.core.business.common.did.DidPublicKeyLoader;
import ch.admin.bj.swiyu.core.business.common.email.EmailCommandPublisher;
import ch.admin.bj.swiyu.core.business.common.exceptions.InvalidPaginationApiException;
import ch.admin.bj.swiyu.core.business.common.exceptions.ObjectCountLimitApiException;
import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceNotFoundException;
import ch.admin.bj.swiyu.core.business.common.features.FeaturesProperties;
import ch.admin.bj.swiyu.core.business.modules.identifier.config.IdentifierSchemaConfig;
import ch.admin.bj.swiyu.core.business.modules.identifier.domain.IdentifierEntry;
import ch.admin.bj.swiyu.core.business.modules.identifier.domain.IdentifierValidator;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryMapper;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryService;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListDatastoreStatusDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryMetadataDto;
import ch.admin.bj.swiyu.core.business.modules.status.config.StatusListSchemaConfig;
import ch.admin.bj.swiyu.core.business.modules.status.config.StatusListsLimitProperties;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntry;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListJwtMetadata;
import ch.admin.bj.swiyu.core.business.modules.status.exceptions.StatusListValidationFailedException;
import ch.admin.bj.swiyu.core.business.test.*;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.registry.identifier.IdentifierRegistryConfig;
import ch.admin.bj.swiyu.registry.identifier.domain.DidEntityRepository;
import ch.admin.bj.swiyu.registry.identifier.domain.IdentifierDatastoreEntityRepository;
import ch.admin.bj.swiyu.registry.status.StatusRegistryConfig;
import ch.admin.bj.swiyu.registry.status.domain.StatusListDatastoreEntityRepository;
import ch.admin.bj.swiyu.registry.status.domain.VcEntityRepository;
import ch.admin.bj.swiyu.registry.status.service.StatusListRegistryService;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.util.unit.DataSize;

/**
 * Example of an integration test for a service class without bootstrapping the whole application.
 */
@DataJpaTest
@ActiveProfiles("test")
@Import(
    {
        DataJpaTestConfiguration.class,
        DataJpaTestKafkaConfiguration.class,
        JsonSchemaConfig.class,
        IdentifierRegistryConfig.class,
        StatusRegistryConfig.class,
        AuditSupport.class,
        StatusListEntryService.class,
        StatusListValidator.class,
        StatusListSchemaConfig.class,
        IdentifierSchemaConfig.class,
        IdentifierEntryService.class,
        IdentifierValidator.class,
        IdentifierEntryMapper.class,
        CryptoIntegrityValidator.class,
        DidPublicKeyLoader.class,
    }
)
@EmbeddedKafka
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@WithAllTestContainerInitializers
@TestMethodOrder(MethodOrderer.MethodName.class)
@WithExtendedJeapAuthenticationToken(issuer = "http://localhost/auth")
class StatusListEntryServiceIT {

    @MockitoBean
    BusinessPartnerService businessPartnerService;

    @MockitoBean
    EmailCommandPublisher emailCommandPublisher;

    @MockitoSpyBean
    StatusListsLimitProperties statusListsLimitProperties;

    @Autowired
    StatusListEntryService statusListEntryService;

    @Autowired
    TestRepositories repos;

    @Autowired
    StatusListRegistryService statusListRegistryService;

    @Autowired
    StatusListDatastoreEntityRepository statusListDatastoreEntityRepository;

    @Autowired
    VcEntityRepository vcEntityRepository;

    @Autowired
    IdentifierDatastoreEntityRepository identifierDatastoreEntityRepository;

    @Autowired
    DidEntityRepository didEntityRepository;

    @Autowired
    TestEntityManager testEntityManager;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    FeaturesProperties featuresProperties;

    @MockitoBean // registers a callback so we can verify the sent message
    JeapKafkaMessageCallback kafkaMsgCallback;

    @MockitoBean // these tests verify the outbox entry and the callback, not the Kafka delivery
    DeferredMessageSender deferredMessageSender;

    // A few tests should skip certain validations
    @MockitoSpyBean
    StatusListValidator statusListValidator;

    @BeforeEach
    void setUp() {
        repos.truncateTables();

        reset(kafkaMsgCallback);
        when(statusListsLimitProperties.minSize()).thenReturn(DataSize.ofBytes(200));
        when(statusListsLimitProperties.maxSize()).thenReturn(DataSize.ofKilobytes(200));
        when(statusListsLimitProperties.maxAge()).thenReturn(Duration.ofDays(10_000));

        IdentifierRegistryTestData.clear(identifierDatastoreEntityRepository, didEntityRepository);
        IdentifierRegistryTestData.seedDidTdwLog(
            identifierDatastoreEntityRepository,
            didEntityRepository,
            VALID_STATUS_LIST_ISSUER_A_DID,
            VALID_STATUS_LIST_ISSUER_A_DID_LOG
        );
        IdentifierRegistryTestData.seedDidTdwLog(
            identifierDatastoreEntityRepository,
            didEntityRepository,
            VALID_STATUS_LIST_ISSUER_B_DID,
            VALID_STATUS_LIST_ISSUER_B_DID_LOG
        );
    }

    @Test
    void createStatusListEntry() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        // WHEN
        var statusListEntry = statusListEntryService.createStatusListEntry(partnerId);
        // THEN
        assertThat(statusListEntry.id()).isNotNull();
        assertThat(statusListEntry.statusRegistryUrl()).isEqualTo(
            "TEST.DATAURL/%s.jwt".formatted(statusListEntry.id())
        );
    }

    @Test
    void createStatusListEntryLimitReached() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        when(statusListsLimitProperties.defaultMaxCount()).thenReturn((long) 2);
        statusListEntryService.createStatusListEntry(partnerId);
        statusListEntryService.createStatusListEntry(partnerId);
        assertThatException()
            .isThrownBy(() -> statusListEntryService.createStatusListEntry(partnerId))
            // THEN
            .withMessage("Object count limit reached.")
            .matches(e -> {
                var ex = Assertions.assertInstanceOf(ObjectCountLimitApiException.class, e);
                Assertions.assertLinesMatch(
                    List.of("Resources belonging to statuslist_entries has a maximum count of 2."),
                    ex.getAdditionalDetails()
                );
                return true;
            });
    }

    @Test
    void getLimits_returnsCorrectValues() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        when(statusListsLimitProperties.defaultMaxCount()).thenReturn(5L);
        var limitsEmpty = statusListEntryService.getLimits(partnerId);
        assertThat(limitsEmpty.count().current()).isZero();
        assertThat(limitsEmpty.count().max()).isEqualTo(5L);
        // WHEN create an entry
        statusListEntryService.createStatusListEntry(partnerId);
        // THEN limits reflect count 1
        var limitsAfter = statusListEntryService.getLimits(partnerId);
        assertThat(limitsAfter.count().current()).isEqualTo(1);
        assertThat(limitsAfter.count().max()).isEqualTo(5L);
    }

    @Test
    void updateStatusListEntry() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        repos.identifierEntry.save(identifierEntry_Initialized(partnerId, VALID_STATUS_LIST_ISSUER_A_DID));
        // Commit the creation so its audit callback is delivered, then reset so only the update audit is counted
        commitForCallbackVerification();
        reset(kafkaMsgCallback);
        // WHEN / THEN
        Assertions.assertDoesNotThrow(() ->
            statusListEntryService.updateStatusListEntry(
                partnerId,
                statusListEntryId,
                VALID_STATUS_LIST_VC_FROM_ISSUER_A
            )
        );
        // check audit
        verifyAuditCommandWasSent(statusListEntryId.toString());
    }

    @Test
    void updateStatusListEntry_legacyEntryWithoutIssuer_succeedsAndStaysEligibleForBackfillWithToggleOff() {
        // GIVEN a legacy pre-migration entry: uploaded, but no stored metadata yet
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        repos.identifierEntry.save(new IdentifierEntry(DID_ENTRY_ID_FROM_ISSUER_A, partnerId));
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        statusListRegistryService.publishStatusList(statusListEntryId, VALID_STATUS_LIST_VC_FROM_ISSUER_A);
        jdbcTemplate.update(
            """
            UPDATE status_list_entry
            SET upload_count = 1,
                issued_at = NULL,
                issuer_identifier_entry_id = NULL
            WHERE status_registry_entry_id = ?
            """,
            statusListEntryId
        );
        testEntityManager.clear();
        // Commit the setup so its audit callback is delivered, then reset so only the update audit is counted
        commitForCallbackVerification();
        reset(kafkaMsgCallback);

        // WHEN toggle off, a subsequent upload validates against the old status list
        var previousToggle = featuresProperties.getEidartfe7688StatusWriteOptimization();
        featuresProperties.setEidartfe7688StatusWriteOptimization(false);
        try {
            Assertions.assertDoesNotThrow(() ->
                statusListEntryService.updateStatusListEntry(
                    partnerId,
                    statusListEntryId,
                    VALID_STATUS_LIST_VC_FROM_ISSUER_A
                )
            );
        } finally {
            featuresProperties.setEidartfe7688StatusWriteOptimization(previousToggle);
        }

        // THEN the core entry is incremented, the registry was published, and the issuer stays for backfill
        var entry = repos.statusListEntry.findById(statusListEntryId).orElseThrow();
        assertThat(entry.getUploadCount()).isEqualTo(2);
        assertThat(entry.getCurrentStatusListJwtMetadata()).isNotNull();
        assertThat(entry.getCurrentStatusListJwtMetadata().issuerIdentifierEntryId()).isNull();
        assertThat(entry.getCurrentStatusListJwtMetadata().issuedAt()).isEqualTo(Instant.ofEpochSecond(1747392354L));
        assertThat(statusListRegistryService.findStatusListVc(statusListEntryId)).contains(
            VALID_STATUS_LIST_VC_FROM_ISSUER_A
        );
        assertThat(statusListEntryService.findStatusRegistryEntryIdsMissingMetadata()).contains(statusListEntryId);
        verifyAuditCommandWasSent(statusListEntryId.toString());
    }

    @Test
    void updateStatusListEntry_validation() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();

        // WHEN Wrongly serialized jwt is sent
        var exception = Assertions.assertThrows(StatusListValidationFailedException.class, () ->
            statusListEntryService.updateStatusListEntry(partnerId, statusListEntryId, null)
        );

        // THEN Throw general exception
        assertThat(exception.getMessage()).isEqualTo("Provided status list resource is invalid.");
        assertThat(exception.getAdditionalDetails().getFirst()).isEqualTo("Status list VC is null or empty");
    }

    @Test
    void getStatusListEntryList() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        statusListEntryService.createStatusListEntry(partnerId);
        statusListEntryService.createStatusListEntry(partnerId);
        statusListEntryService.createStatusListEntry(partnerId);
        var pagination = PageRequest.of(1, 2);
        // WHEN
        var result = statusListEntryService.getPagedByBusinessPartner(partnerId, pagination);
        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getTotalElements()).isEqualTo(3);
        assertThat(result.getTotalPages()).isEqualTo(2);
        assertThat(result.getNumber()).isEqualTo(1);
        assertThat(result.getSize()).isEqualTo(2);
        assertThat(result.getContent()).hasSize(1);
    }

    private void commitForCallbackVerification() {
        // The onSend callbacks run after transaction commit, so commit before asserting on them
        repos.commit();
        repos.startNewTransaction();
    }

    private void verifyAuditCommandWasSent(String auditObjectId) {
        commitForCallbackVerification();
        var messageCaptor = ArgumentCaptor.forClass(CreateAuditRecordCommand.class);
        verify(kafkaMsgCallback, times(1)).onSend(messageCaptor.capture(), any());
        var msg = messageCaptor.getValue();
        assertThat(msg.getPayload().getAuditedData().getId()).isEqualTo(auditObjectId);
    }

    @Test
    void statusListValid() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        repos.identifierEntry.save(identifierEntry_Initialized(partnerId, VALID_STATUS_LIST_ISSUER_A_DID));
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        var statusListEntry = repos.statusListEntry.findById(statusListEntryId).orElseThrow();

        // WHEN / THEN no error
        Assertions.assertDoesNotThrow(() ->
            statusListValidator.validateStatusListVc(statusListEntry, VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );
    }

    @Test
    void statusListInvalid_throwsWithStatusListNotFromSameIssuer() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        repos.identifierEntry.save(identifierEntry_Initialized(partnerId, VALID_STATUS_LIST_ISSUER_B_DID));
        statusListEntryService.updateStatusListEntry(partnerId, statusListEntryId, VALID_STATUS_LIST_VC_FROM_ISSUER_B);
        var entry = repos.statusListEntry.findById(statusListEntryId).orElseThrow();

        // WHEN / THEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, StatusTestData.VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN Throw general exception
        assertThat(exception.getMessage()).contains("Provided status list resource is invalid");
        assertThat(exception.getAdditionalDetails()).hasSize(1);
        assertThat(exception.getAdditionalDetails().getFirst()).contains(
            "Statuslist VC issuer does not match the issuer of the already uploaded statuslist."
        );
    }

    @Test
    void swissProfile_v1_0_0_valid() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        repos.identifierEntry.save(identifierEntry_Initialized(partnerId, VALID_STATUS_LIST_ISSUER_A_DID));
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        var entry = repos.statusListEntry.findById(statusListEntryId).orElseThrow();
        doNothing().when(statusListValidator).checkStatusListCryptoIntegrity(any());

        // WHEN / THEN no error
        Assertions.assertDoesNotThrow(() ->
            statusListValidator.validateStatusListVcV2(entry, VALID_SWISS_PROFILE_STATUS_LIST_VC)
        );
    }

    @Test
    void updateStatusListEntryV2_storesIssuedAtAndIssuerIdentifierEntryId() throws Exception {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var metadata = StatusListJwtMetadataParser.parse(SignedJWT.parse(VALID_SWISS_PROFILE_STATUS_LIST_VC));
        repos.identifierEntry.save(new IdentifierEntry(metadata.issuerIdentifierEntryId(), partnerId));
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        doNothing().when(statusListValidator).checkStatusListCryptoIntegrity(any());

        // WHEN
        statusListEntryService.updateStatusListEntryV2(
            partnerId,
            statusListEntryId,
            VALID_SWISS_PROFILE_STATUS_LIST_VC
        );

        // THEN
        var entry = repos.statusListEntry.findById(statusListEntryId).orElseThrow();
        assertThat(entry.getUploadCount()).isEqualTo(1);
        assertThat(entry.getCurrentStatusListJwtMetadata()).isEqualTo(metadata);
    }

    @Test
    void updateStatusListEntryV2_secondUploadAdvancesIssuedAtAndKeepsIssuer() throws Exception {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var firstMetadata = StatusListJwtMetadataParser.parse(SignedJWT.parse(VALID_SWISS_PROFILE_STATUS_LIST_VC));
        repos.identifierEntry.save(new IdentifierEntry(firstMetadata.issuerIdentifierEntryId(), partnerId));
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        doNothing().when(statusListValidator).checkStatusListCryptoIntegrity(any());
        statusListEntryService.updateStatusListEntryV2(
            partnerId,
            statusListEntryId,
            VALID_SWISS_PROFILE_STATUS_LIST_VC
        );

        // WHEN
        var secondIssuedAt = firstMetadata.issuedAt().plusSeconds(3600);
        statusListEntryService.updateStatusListEntryV2(
            partnerId,
            statusListEntryId,
            withIssuedAt(VALID_SWISS_PROFILE_STATUS_LIST_VC, secondIssuedAt)
        );

        // THEN
        var entry = repos.statusListEntry.findById(statusListEntryId).orElseThrow();
        assertThat(entry.getUploadCount()).isEqualTo(2);
        assertThat(entry.getCurrentStatusListJwtMetadata()).isEqualTo(
            new StatusListJwtMetadata(secondIssuedAt, firstMetadata.issuerIdentifierEntryId())
        );
    }

    @Test
    void statusListEntry_withUnknownIssuerIdentifierEntryId_isRejectedByForeignKey() {
        // GIVEN an uploaded entry referencing an identifier entry that does not exist
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var entry = new StatusListEntry(UUID.randomUUID(), partnerId);
        entry.recordInitialUpload(Instant.now(), UUID.randomUUID());

        // WHEN / THEN the database foreign key rejects it
        assertThatException()
            .isThrownBy(() -> repos.statusListEntry.saveAndFlush(entry))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deleteAllUnusedStatusListBefore_deletesOldUnusedEntriesOfAllPartners() {
        // GIVEN
        var partnerA = repos.businessPartner.save(businessPartnerDefault()).getId();
        var partnerB = repos.businessPartner.save(BusinessEntityTestData.businessPartnerB()).getId();
        var oldUnusedA = saveEntryWithRegistry(partnerA, 0);
        var oldUnusedB = saveEntryWithRegistry(partnerB, 0);
        var uploadedEntry = saveEntry(partnerA, 1);
        var cutoff = cutOffAfter(oldUnusedA, oldUnusedB, uploadedEntry);

        // WHEN
        var deleted = statusListEntryService.deleteAllUnusedStatusListBefore(cutoff);

        // THEN returned DTOs only for old unused entries of both partners
        assertThat(deleted)
            .extracting(StatusListEntryDto::id)
            .containsExactlyInAnyOrder(oldUnusedA.getStatusRegistryEntryId(), oldUnusedB.getStatusRegistryEntryId());
        assertThat(deleted).allSatisfy(dto -> assertThat(dto.createdAt()).isBefore(cutoff));
        // removed from the core repository
        assertThat(repos.statusListEntry.findById(oldUnusedA.getStatusRegistryEntryId())).isEmpty();
        assertThat(repos.statusListEntry.findById(oldUnusedB.getStatusRegistryEntryId())).isEmpty();
        assertThat(repos.statusListEntry.findAll())
            .extracting(StatusListEntry::getStatusRegistryEntryId)
            .containsExactly(uploadedEntry.getStatusRegistryEntryId());
        // registry hardDelete removed the datastore entries
        assertThat(statusListDatastoreEntityRepository.findById(oldUnusedA.getStatusRegistryEntryId())).isEmpty();
        assertThat(statusListDatastoreEntityRepository.findById(oldUnusedB.getStatusRegistryEntryId())).isEmpty();
        // deletion audit published for every deleted entry
        verifyDeletedAudits(
            Map.of(oldUnusedA.getStatusRegistryEntryId(), partnerA, oldUnusedB.getStatusRegistryEntryId(), partnerB)
        );
    }

    @Test
    void deleteAllUnusedStatusListBefore_doesNotDeleteEntryCreatedAtCutoff() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var entry = saveEntryWithRegistry(partnerId, 0);
        var persistedCreatedAt = repos.statusListEntry
            .findById(entry.getStatusRegistryEntryId())
            .orElseThrow()
            .getAuditMetadata()
            .getCreatedAt();

        // WHEN cutoff equals the saved entry's createdAt
        var deleted = statusListEntryService.deleteAllUnusedStatusListBefore(persistedCreatedAt);

        // THEN strict comparison: an entry at the cutoff is not deleted
        assertThat(deleted).isEmpty();
        assertThat(repos.statusListEntry.findById(entry.getStatusRegistryEntryId())).isPresent();
        assertThat(statusListDatastoreEntityRepository.findById(entry.getStatusRegistryEntryId())).isPresent();
        commitForCallbackVerification();
        verifyNoInteractions(kafkaMsgCallback);
    }

    @Test
    void deleteAllUnusedStatusListBefore_doesNotDeleteEntriesCreatedAfterCutoff() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var cutoff = Instant.now().minus(Duration.ofDays(1));
        var entry = saveEntry(partnerId, 0);
        assertThat(entry.getAuditMetadata().getCreatedAt()).isAfter(cutoff);

        // WHEN
        var deleted = statusListEntryService.deleteAllUnusedStatusListBefore(cutoff);

        // THEN
        assertThat(deleted).isEmpty();
        assertThat(repos.statusListEntry.findById(entry.getStatusRegistryEntryId())).isPresent();
        commitForCallbackVerification();
        verifyNoInteractions(kafkaMsgCallback);
    }

    @Test
    void deleteAllUnusedStatusListBefore_doesNotDeleteUploadedEntries() {
        // GIVEN
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var uploadedEntry = saveEntry(partnerId, 2);
        var cutoff = uploadedEntry.getAuditMetadata().getCreatedAt().plusSeconds(1);

        // WHEN
        var deleted = statusListEntryService.deleteAllUnusedStatusListBefore(cutoff);

        // THEN
        assertThat(deleted).isEmpty();
        assertThat(repos.statusListEntry.findById(uploadedEntry.getStatusRegistryEntryId())).isPresent();
        commitForCallbackVerification();
        verifyNoInteractions(kafkaMsgCallback);
    }

    @Test
    void deleteAllUnusedStatusListBefore_noMatchingEntries_returnsEmptyWithoutDeleting() {
        // GIVEN none
        // WHEN
        var deleted = statusListEntryService.deleteAllUnusedStatusListBefore(Instant.now());

        // THEN
        assertThat(deleted).isEmpty();
        assertThat(repos.statusListEntry.findAll()).isEmpty();
        commitForCallbackVerification();
        verifyNoInteractions(kafkaMsgCallback);
    }

    @Test
    void deleteAllUnusedStatusListOfBusinessPartnerBefore_deletesOnlyOldUnusedEntriesOfGivenPartner() {
        // GIVEN
        var partnerA = repos.businessPartner.save(businessPartnerDefault()).getId();
        var partnerB = repos.businessPartner.save(BusinessEntityTestData.businessPartnerB()).getId();
        var oldUnusedA1 = saveEntryWithRegistry(partnerA, 0);
        var oldUnusedA2 = saveEntryWithRegistry(partnerA, 0);
        var uploadedEntryA = saveEntry(partnerA, 2);
        var oldUnusedB = saveEntryWithRegistry(partnerB, 0);
        var cutoff = cutOffAfter(oldUnusedA1, oldUnusedA2, uploadedEntryA, oldUnusedB);

        // WHEN
        var deleted = statusListEntryService.deleteAllUnusedStatusListOfBusinessPartnerBefore(partnerA, cutoff);

        // THEN only old unused entries of partner A are deleted and returned
        assertThat(deleted)
            .extracting(StatusListEntryDto::id)
            .containsExactlyInAnyOrder(oldUnusedA1.getStatusRegistryEntryId(), oldUnusedA2.getStatusRegistryEntryId());
        assertThat(repos.statusListEntry.findById(oldUnusedA1.getStatusRegistryEntryId())).isEmpty();
        assertThat(repos.statusListEntry.findById(oldUnusedA2.getStatusRegistryEntryId())).isEmpty();
        assertThat(repos.statusListEntry.findAll())
            .extracting(StatusListEntry::getStatusRegistryEntryId)
            .containsExactlyInAnyOrder(
                uploadedEntryA.getStatusRegistryEntryId(),
                oldUnusedB.getStatusRegistryEntryId()
            );
        assertThat(statusListDatastoreEntityRepository.findById(oldUnusedA1.getStatusRegistryEntryId())).isEmpty();
        assertThat(statusListDatastoreEntityRepository.findById(oldUnusedA2.getStatusRegistryEntryId())).isEmpty();
        assertThat(statusListDatastoreEntityRepository.findById(oldUnusedB.getStatusRegistryEntryId())).isPresent();
        verifyDeletedAudits(
            Map.of(oldUnusedA1.getStatusRegistryEntryId(), partnerA, oldUnusedA2.getStatusRegistryEntryId(), partnerA)
        );
    }

    @Test
    void hardDeleteStatusListEntry_deletesUploadedEntryMetadataAndRegistryAndAudits() {
        // GIVEN an uploaded status list of a non-default partner with metadata in core and data in the status registry
        var partnerId = repos.businessPartner.save(BusinessEntityTestData.businessPartnerB()).getId();
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        statusListRegistryService.publishStatusList(statusListEntryId, VALID_STATUS_LIST_VC_FROM_ISSUER_A);
        var issuerIdentifierEntryId = UUID.randomUUID();
        repos.identifierEntry.saveAndFlush(new IdentifierEntry(issuerIdentifierEntryId, partnerId));
        var entry = repos.statusListEntry.findById(statusListEntryId).orElseThrow();
        entry.recordInitialUpload(Instant.ofEpochSecond(1747392354L), issuerIdentifierEntryId);
        repos.statusListEntry.saveAndFlush(entry);
        testEntityManager.clear();
        commitForCallbackVerification();
        reset(kafkaMsgCallback);

        // WHEN
        statusListEntryService.hardDeleteStatusListEntry(statusListEntryId);

        // THEN the core entry and the registry data are gone and the deletion was audited
        assertThat(repos.statusListEntry.findById(statusListEntryId)).isEmpty();
        assertThat(statusListDatastoreEntityRepository.findById(statusListEntryId)).isEmpty();
        assertThat(vcEntityRepository.findByBase_Id(statusListEntryId)).isEmpty();
        verifyDeletedAudits(Map.of(statusListEntryId, partnerId));
    }

    @Test
    void hardDeleteStatusListEntry_isIdempotent() {
        // GIVEN an unused status list entry
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var entry = saveEntryWithRegistry(partnerId, 0);
        statusListEntryService.hardDeleteStatusListEntry(entry.getStatusRegistryEntryId());

        // WHEN called again
        Assertions.assertDoesNotThrow(() ->
            statusListEntryService.hardDeleteStatusListEntry(entry.getStatusRegistryEntryId())
        );

        // THEN the entry stays deleted and was audited only once
        assertThat(repos.statusListEntry.findById(entry.getStatusRegistryEntryId())).isEmpty();
        verifyDeletedAudits(Map.of(entry.getStatusRegistryEntryId(), partnerId));
    }

    @Test
    void hardDeleteStatusListEntry_unknownEntry_isNoOpWithoutAudit() {
        // WHEN / THEN deleting an unknown entry succeeds without auditing anything
        Assertions.assertDoesNotThrow(() -> statusListEntryService.hardDeleteStatusListEntry(UUID.randomUUID()));
        commitForCallbackVerification();
        verifyNoInteractions(kafkaMsgCallback);
    }

    @Test
    void getStatusListEntryMetadata_returnsManagementAndRegistryMetadata() {
        // GIVEN an uploaded status list with metadata in core and data in the status registry
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        statusListRegistryService.publishStatusList(statusListEntryId, VALID_STATUS_LIST_VC_FROM_ISSUER_A);
        var issuerIdentifierEntryId = UUID.randomUUID();
        repos.identifierEntry.saveAndFlush(new IdentifierEntry(issuerIdentifierEntryId, partnerId));
        var entry = repos.statusListEntry.findById(statusListEntryId).orElseThrow();
        entry.recordInitialUpload(Instant.ofEpochSecond(1747392354L), issuerIdentifierEntryId);
        repos.statusListEntry.saveAndFlush(entry);

        // WHEN
        var metadata = statusListEntryService.getStatusListEntryMetadata(statusListEntryId);

        // THEN management metadata
        assertThat(metadata.statusRegistryEntryId()).isEqualTo(statusListEntryId);
        assertThat(metadata.businessEntityId()).isEqualTo(partnerId);
        assertThat(metadata.uploadCount()).isEqualTo(1);
        assertThat(metadata.currentStatusListJwtMetadata()).isNotNull();
        assertThat(metadata.currentStatusListJwtMetadata().issuedAt()).isEqualTo(Instant.ofEpochSecond(1747392354L));
        assertThat(metadata.currentStatusListJwtMetadata().issuerIdentifierEntryId()).isEqualTo(
            issuerIdentifierEntryId
        );
        assertThat(metadata.createdAt()).isNotNull();
        assertThat(metadata.lastModifiedAt()).isNotNull();
        // THEN registry metadata
        assertThat(metadata.registry()).isNotNull();
        assertThat(metadata.registry().id()).isEqualTo(statusListEntryId);
        assertThat(metadata.registry().status().name()).isEqualTo("ACTIVE");
        assertThat(metadata.registry().createdAt()).isNotNull();
        assertThat(metadata.registry().lastModifiedAt()).isNotNull();
        assertThat(metadata.registry().vcs()).hasSize(1);
        var vcMetadata = metadata.registry().vcs().getFirst();
        assertThat(vcMetadata.vcType()).isEqualTo("TokenStatusListJWT");
        assertThat(vcMetadata.isConfigured()).isTrue();
        assertThat(vcMetadata.readUri()).isEqualTo("TEST.DATAURL/%s.jwt".formatted(statusListEntryId));
    }

    @Test
    void getStatusListEntryMetadata_missingRegistryEntry_returnsNullRegistry() {
        // GIVEN a management entry without a registry entry and without upload metadata
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var statusListEntryId = statusListEntryService.createStatusListEntry(partnerId).id();
        statusListRegistryService.hardDelete(List.of(statusListEntryId));

        // WHEN
        var metadata = statusListEntryService.getStatusListEntryMetadata(statusListEntryId);

        // THEN
        assertThat(metadata.statusRegistryEntryId()).isEqualTo(statusListEntryId);
        assertThat(metadata.businessEntityId()).isEqualTo(partnerId);
        assertThat(metadata.uploadCount()).isZero();
        assertThat(metadata.currentStatusListJwtMetadata()).isNull();
        assertThat(metadata.registry()).isNull();
    }

    @Test
    void getStatusListEntryMetadata_unknownEntry_throwsNotFound() {
        // WHEN / THEN
        assertThatException()
            .isThrownBy(() -> statusListEntryService.getStatusListEntryMetadata(UUID.randomUUID()))
            .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getPagedStatusListEntryMetadata_returnsPageAcrossPartnersWithMetadata() {
        // GIVEN three entries across two partners: one published, one setup, one without registry entry
        var partnerA = repos.businessPartner.save(businessPartnerDefault()).getId();
        var partnerB = repos.businessPartner.save(BusinessEntityTestData.businessPartnerB()).getId();
        var publishedEntryId = statusListEntryService.createStatusListEntry(partnerA).id();
        statusListRegistryService.publishStatusList(publishedEntryId, VALID_STATUS_LIST_VC_FROM_ISSUER_A);
        var setupEntryId = statusListEntryService.createStatusListEntry(partnerB).id();
        var missingRegistryEntryId = statusListEntryService.createStatusListEntry(partnerA).id();
        statusListRegistryService.hardDelete(List.of(missingRegistryEntryId));
        var sort = Sort.by(Sort.Direction.ASC, "statusRegistryEntryId");

        // WHEN
        var firstPage = statusListEntryService.getPagedStatusListEntryMetadata(PageRequest.of(0, 2, sort));
        var secondPage = statusListEntryService.getPagedStatusListEntryMetadata(PageRequest.of(1, 2, sort));
        var sortedByCreatedAt = statusListEntryService.getPagedStatusListEntryMetadata(
            PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "createdAt"))
        );
        assertThat(sortedByCreatedAt.getTotalElements()).isEqualTo(3);

        // THEN pagination
        assertThat(firstPage.getTotalElements()).isEqualTo(3);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(firstPage.getNumber()).isZero();
        assertThat(firstPage.getSize()).isEqualTo(2);
        assertThat(firstPage.getContent()).hasSize(2);
        assertThat(secondPage.getContent()).hasSize(1);
        var allMetadata = new ArrayList<>(firstPage.getContent());
        allMetadata.addAll(secondPage.getContent());
        assertThat(allMetadata)
            .extracting(StatusListEntryMetadataDto::statusRegistryEntryId)
            .containsExactlyInAnyOrder(publishedEntryId, setupEntryId, missingRegistryEntryId);

        // THEN metadata content
        var published = metadataOf(allMetadata, publishedEntryId);
        assertThat(published.businessEntityId()).isEqualTo(partnerA);
        assertThat(published.createdAt()).isNotNull();
        assertThat(published.lastModifiedAt()).isNotNull();
        assertThat(published.registry()).isNotNull();
        assertThat(published.registry().status()).isEqualTo(StatusListDatastoreStatusDto.ACTIVE);
        assertThat(published.registry().vcs().getFirst().isConfigured()).isTrue();
        var setup = metadataOf(allMetadata, setupEntryId);
        assertThat(setup.registry()).isNotNull();
        assertThat(setup.registry().status()).isEqualTo(StatusListDatastoreStatusDto.SETUP);
        assertThat(setup.registry().vcs().getFirst().isConfigured()).isFalse();
        assertThat(setup.registry().vcs().getFirst().readUri()).isEqualTo(
            "TEST.DATAURL/%s.jwt".formatted(setupEntryId)
        );
        assertThat(metadataOf(allMetadata, missingRegistryEntryId).registry()).isNull();
    }

    @Test
    void getPagedStatusListEntryMetadata_unsupportedSortField_throwsInvalidPagination() {
        // WHEN / THEN unknown and non-entity-path DTO fields are rejected as invalid pagination
        for (var field : List.of("unknownField", "registry", "currentStatusListJwtMetadata")) {
            assertThatException()
                .isThrownBy(() ->
                    statusListEntryService.getPagedStatusListEntryMetadata(PageRequest.of(0, 10, Sort.by(field)))
                )
                .isInstanceOf(InvalidPaginationApiException.class);
        }
    }

    private static StatusListEntryMetadataDto metadataOf(List<StatusListEntryMetadataDto> metadata, UUID id) {
        return metadata
            .stream()
            .filter(entry -> entry.statusRegistryEntryId().equals(id))
            .findFirst()
            .orElseThrow();
    }

    private StatusListEntry saveEntryWithRegistry(UUID partnerId, int uploadCount) {
        var statusRegistryEntryId = statusListRegistryService.createDatastoreEntry().id();
        return saveEntry(statusRegistryEntryId, partnerId, uploadCount);
    }

    private StatusListEntry saveEntry(UUID partnerId, int uploadCount) {
        return saveEntry(UUID.randomUUID(), partnerId, uploadCount);
    }

    private StatusListEntry saveEntry(UUID statusRegistryEntryId, UUID partnerId, int uploadCount) {
        var entry = new StatusListEntry(statusRegistryEntryId, partnerId);
        if (uploadCount > 0) {
            var issuerIdentifierEntryId = UUID.randomUUID();
            repos.identifierEntry.saveAndFlush(new IdentifierEntry(issuerIdentifierEntryId, partnerId));
            entry.recordInitialUpload(Instant.now(), issuerIdentifierEntryId);
            for (var i = 1; i < uploadCount; i++) {
                entry.recordSubsequentUpload(Instant.now());
            }
        }
        var saved = repos.statusListEntry.saveAndFlush(entry);
        testEntityManager.clear();
        return saved;
    }

    private static String withIssuedAt(String jwt, Instant issuedAt) {
        var parts = jwt.split("\\.");
        var payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        var updatedPayload = payload.replaceFirst("\"iat\":\\d+", "\"iat\":" + issuedAt.getEpochSecond());
        var encodedPayload = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(updatedPayload.getBytes(StandardCharsets.UTF_8));
        return parts[0] + "." + encodedPayload + "." + parts[2];
    }

    private Instant cutOffAfter(StatusListEntry... entries) {
        return List.of(entries)
            .stream()
            .map(entry -> entry.getAuditMetadata().getCreatedAt())
            .max(Instant::compareTo)
            .orElseThrow()
            .plusSeconds(1);
    }

    private void verifyDeletedAudits(Map<UUID, UUID> expectedIdToBusinessPartnerId) {
        commitForCallbackVerification();
        var messageCaptor = ArgumentCaptor.forClass(CreateAuditRecordCommand.class);
        verify(kafkaMsgCallback, times(expectedIdToBusinessPartnerId.size())).onSend(messageCaptor.capture(), any());
        var messages = messageCaptor.getAllValues();
        assertThat(messages)
            .extracting(m -> m.getPayload().getAuditedData().getId())
            .containsExactlyInAnyOrderElementsOf(
                expectedIdToBusinessPartnerId.keySet().stream().map(UUID::toString).toList()
            );
        assertThat(messages).allSatisfy(msg -> {
            var auditedObjectId = msg.getPayload().getAuditedData().getId();
            assertThat(getEventDataByKey(msg, BUSINESS_PARTNER_ID.getKey())).isEqualTo(
                expectedIdToBusinessPartnerId.get(UUID.fromString(auditedObjectId)).toString()
            );
            assertThat(msg.getPayload().getEvent().getType()).isEqualTo(AuditEventType.DELETED);
            assertThat(msg.getPayload().getEvent().getContext().getUseCase()).isEqualTo(
                AuditUseCase.STATUS_LIST_DELETED.name()
            );
            assertThat(((AuditUser) msg.getPayload().getTrigger()).getId()).isEqualTo("subject");
            assertThat(((AuditUser) msg.getPayload().getTrigger()).getIdentityProvider()).isEqualTo(
                "http://localhost/auth"
            );
        });
    }

    private static String getEventDataByKey(CreateAuditRecordCommand message, String key) {
        return message
            .getPayload()
            .getEvent()
            .getEventData()
            .stream()
            .filter(d -> d.getKey().equals(key))
            .findFirst()
            .orElseThrow()
            .getValue();
    }
}
