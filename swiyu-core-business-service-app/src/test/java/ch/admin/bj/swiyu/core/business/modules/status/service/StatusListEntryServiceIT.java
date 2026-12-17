package ch.admin.bj.swiyu.core.business.modules.status.service;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerDefault;
import static ch.admin.bj.swiyu.core.business.test.IdentifierTestData.identifierEntry_Initialized;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatException;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

import ch.admin.bit.jeap.audit.record.create.AuditEventType;
import ch.admin.bit.jeap.audit.record.create.AuditUser;
import ch.admin.bit.jeap.audit.record.create.CreateAuditRecordCommand;
import ch.admin.bit.jeap.messaging.kafka.interceptor.JeapKafkaMessageCallback;
import ch.admin.bj.swiyu.core.business.common.audit.AuditSupport;
import ch.admin.bj.swiyu.core.business.common.audit.AuditUseCase;
import ch.admin.bj.swiyu.core.business.common.config.JsonSchemaConfig;
import ch.admin.bj.swiyu.core.business.common.did.CryptoIntegrityValidator;
import ch.admin.bj.swiyu.core.business.common.did.DidPublicKeyLoader;
import ch.admin.bj.swiyu.core.business.common.email.EmailCommandPublisher;
import ch.admin.bj.swiyu.core.business.common.exceptions.ObjectCountLimitApiException;
import ch.admin.bj.swiyu.core.business.modules.identifier.config.IdentifierSchemaConfig;
import ch.admin.bj.swiyu.core.business.modules.identifier.domain.IdentifierValidator;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryMapper;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryService;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryDto;
import ch.admin.bj.swiyu.core.business.modules.status.config.StatusListSchemaConfig;
import ch.admin.bj.swiyu.core.business.modules.status.config.StatusListsLimitProperties;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntry;
import ch.admin.bj.swiyu.core.business.modules.status.exceptions.StatusListValidationFailedException;
import ch.admin.bj.swiyu.core.business.test.*;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.registry.status.StatusRegistryConfig;
import ch.admin.bj.swiyu.registry.status.domain.StatusListDatastoreEntityRepository;
import ch.admin.bj.swiyu.registry.status.service.StatusListRegistryService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.util.unit.DataSize;
import org.springframework.web.client.RestClient;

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

    @MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
    @Qualifier("didResolverClient")
    RestClient didResolverClient;

    @Autowired
    StatusListEntryService statusListEntryService;

    @Autowired
    TestRepositories repos;

    @Autowired
    StatusListRegistryService statusListRegistryService;

    @Autowired
    StatusListDatastoreEntityRepository statusListDatastoreEntityRepository;

    @Autowired
    TestEntityManager testEntityManager;

    @MockitoBean // registers a callback so we can verify the sent message
    JeapKafkaMessageCallback kafkaMsgCallback;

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

        when(
            didResolverClient.get().uri(startsWith(VALID_STATUS_LIST_ISSUER_A_DID_URL)).retrieve().body(String.class)
        ).thenReturn(VALID_STATUS_LIST_ISSUER_A_DID_LOG);
        when(
            didResolverClient.get().uri(startsWith(VALID_STATUS_LIST_ISSUER_B_DID_URL)).retrieve().body(String.class)
        ).thenReturn(VALID_STATUS_LIST_ISSUER_B_DID_LOG);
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
        reset(kafkaMsgCallback); // reset after create so only the update audit is counted during verifyAuditCommandWasSent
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

    private void verifyAuditCommandWasSent(String auditObjectId) {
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
            statusListValidator.validateStatusListVcV2(entry, VALID_SWISS_PROFILE_STATUS_LIST_VC, null)
        );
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
        verifyDeletedAudits(List.of(oldUnusedA.getStatusRegistryEntryId(), oldUnusedB.getStatusRegistryEntryId()));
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
        verifyDeletedAudits(List.of(oldUnusedA1.getStatusRegistryEntryId(), oldUnusedA2.getStatusRegistryEntryId()));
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
        for (var i = 0; i < uploadCount; i++) {
            entry.increaseUploadCount();
        }
        var saved = repos.statusListEntry.saveAndFlush(entry);
        testEntityManager.clear();
        return saved;
    }

    private Instant cutOffAfter(StatusListEntry... entries) {
        return List.of(entries)
            .stream()
            .map(entry -> entry.getAuditMetadata().getCreatedAt())
            .max(Instant::compareTo)
            .orElseThrow()
            .plusSeconds(1);
    }

    private void verifyDeletedAudits(List<UUID> expectedIds) {
        var messageCaptor = ArgumentCaptor.forClass(CreateAuditRecordCommand.class);
        verify(kafkaMsgCallback, times(expectedIds.size())).onSend(messageCaptor.capture(), any());
        var messages = messageCaptor.getAllValues();
        assertThat(messages)
            .extracting(m -> m.getPayload().getAuditedData().getId())
            .containsExactlyInAnyOrderElementsOf(expectedIds.stream().map(UUID::toString).toList());
        assertThat(messages).allSatisfy(msg -> {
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
}
