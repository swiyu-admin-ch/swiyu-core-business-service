package ch.admin.bj.swiyu.core.business.modules.status.service;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerDefault;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;

import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.config.JsonSchemaConfig;
import ch.admin.bj.swiyu.core.business.common.did.CryptoIntegrityValidator;
import ch.admin.bj.swiyu.core.business.common.did.DidPublicKeyLoader;
import ch.admin.bj.swiyu.core.business.common.email.EmailCommandPublisher;
import ch.admin.bj.swiyu.core.business.modules.identifier.config.IdentifierSchemaConfig;
import ch.admin.bj.swiyu.core.business.modules.identifier.domain.IdentifierValidator;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryMapper;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryService;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.status.config.StatusListSchemaConfig;
import ch.admin.bj.swiyu.core.business.modules.status.config.StatusListsLimitProperties;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntry;
import ch.admin.bj.swiyu.core.business.modules.status.exceptions.StatusListValidationFailedException;
import ch.admin.bj.swiyu.core.business.test.DataJpaTestConfiguration;
import ch.admin.bj.swiyu.core.business.test.DataJpaTestKafkaConfiguration;
import ch.admin.bj.swiyu.core.business.test.IdentifierRegistryTestData;
import ch.admin.bj.swiyu.core.business.test.StatusTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.registry.identifier.IdentifierRegistryConfig;
import ch.admin.bj.swiyu.registry.identifier.domain.DidEntityRepository;
import ch.admin.bj.swiyu.registry.identifier.domain.IdentifierDatastoreEntityRepository;
import ch.admin.bj.swiyu.registry.status.StatusRegistryConfig;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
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
@WithJeapAuthenticationToken(username = "Test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@WithAllTestContainerInitializers
class StatusListValidatorIT {

    @MockitoSpyBean
    StatusListsLimitProperties statusListsLimitProperties;

    @MockitoBean
    EmailCommandPublisher emailCommandPublisher;

    /**
     * Not used by this test, but the email publisher in {@code DataJpaTestKafkaConfiguration} depends on
     * it. Mocking it keeps the slice small - the real service would drag the whole partner dependency
     * graph, including the eGov validation client, into this context.
     */
    @MockitoBean
    BusinessPartnerService businessPartnerService;

    // A few tests should skip certain validations
    @MockitoSpyBean
    StatusListValidator statusListValidator;

    @Autowired
    TestRepositories repos;

    @Autowired
    IdentifierDatastoreEntityRepository identifierDatastoreEntityRepository;

    @Autowired
    DidEntityRepository didEntityRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TestEntityManager testEntityManager;

    @BeforeEach
    void setUp() {
        repos.truncateTables();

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
    void statusListInvalid_throwsDidFailedToLoad() {
        // GIVEN no DID log in the local identifier registry
        IdentifierRegistryTestData.clear(identifierDatastoreEntityRepository, didEntityRepository);
        var entry = new StatusListEntry(VALID_STATUS_LIST_ENTRY_ID_FROM_ISSUER_A, UUID.randomUUID());

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN
        assertThat(exception.getMessage()).contains("Provided status list resource is invalid");
        assertThat(exception.getAdditionalDetails()).hasSize(1);
        assertThat(exception.getAdditionalDetails().getFirst()).contains("VC references DID which cannot be resolved.");
    }

    @Test
    void statusListInvalid_throwsWithVcSizeMinLimit() {
        // GIVEN
        var entry = new StatusListEntry(VALID_STATUS_LIST_ENTRY_ID_FROM_ISSUER_A, UUID.randomUUID());
        when(statusListsLimitProperties.minSize()).thenReturn(DataSize.ofBytes(1500));

        // WHEN // THEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN Throw general exception
        assertThat(exception.getMessage()).contains("Provided status list resource is invalid");
        assertThat(exception.getAdditionalDetails()).hasSize(1);
        assertThat(exception.getAdditionalDetails().getFirst()).contains("Status list VC size");
    }

    @Test
    void statusListInvalid_throwsWithVcSizeMaxLimit() {
        // GIVEN
        var entry = new StatusListEntry(VALID_STATUS_LIST_ENTRY_ID_FROM_ISSUER_A, UUID.randomUUID());
        when(statusListsLimitProperties.maxSize()).thenReturn(DataSize.ofBytes(10));

        // WHEN // THEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN Throw general exception
        assertThat(exception.getMessage()).contains("Provided status list resource is invalid");
        assertThat(exception.getAdditionalDetails()).hasSize(1);
        assertThat(exception.getAdditionalDetails().getFirst()).contains("Status list VC size");
    }

    @Test
    void statusListInvalid_throwsWithBitIncorrect() {
        // GIVEN
        var entry = new StatusListEntry(VALID_STATUS_LIST_ENTRY_ID_FROM_ISSUER_A, UUID.randomUUID());
        // do not check cryptographic integrity as we tampered with the VC to support this scenario
        doNothing().when(statusListValidator).checkStatusListCryptoIntegrity(any());

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(
                entry,
                StatusTestData.INVALID_STATUS_LIST_WITH_WRONG_SIGNAGE_AND_WITH_INVALID_BIT_CONFIGURATION
            )
        );
        // THEN Throw detailed exception
        assertThat(exception.getMessage()).contains("Provided status list resource is invalid");
        assertThat(exception.getAdditionalDetails()).hasSize(1);
        assertThat(exception.getAdditionalDetails().getFirst()).contains(
            "/status_list/bits: does not have a value in the enumeration [1, 2, 4, 8]"
        );
    }

    @Test
    void statusListInvalid_throwsWithJwtInvalid() {
        // GIVEN
        var entry = new StatusListEntry(VALID_STATUS_LIST_ENTRY_ID_FROM_ISSUER_A, UUID.randomUUID());
        // do not check cryptographic integrity as we tampered with the VC to support this scenario
        doNothing().when(statusListValidator).checkStatusListCryptoIntegrity(any());

        // WHEN Wrongly serialized jwt is sent
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(
                entry,
                StatusTestData.INVALID_STATUS_LIST_WITH_INVALID_NON_JSON_JWT_PAYLOAD
            )
        );
        // THEN Throw general exception
        assertThat(exception.getMessage()).contains("Provided status list resource is invalid");
        assertThat(exception.getAdditionalDetails()).hasSize(1);
        assertThat(exception.getAdditionalDetails().getFirst()).contains("Invalid input");
    }

    @Test
    void statusListInvalid_throwsWithCryptographicIntegrityCompromised() {
        // GIVEN
        var entry = new StatusListEntry(VALID_STATUS_LIST_ENTRY_ID_FROM_ISSUER_A, UUID.randomUUID());

        // WHEN Wrongly signed jwt is sent
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, StatusTestData.INVALID_STATUS_LIST_WITH_WRONG_SIGNAGE)
        );

        // THEN Throw general exception
        assertThat(exception.getMessage()).contains("Provided status list resource is invalid");
        assertThat(exception.getAdditionalDetails()).hasSize(1);
        assertThat(exception.getAdditionalDetails().getFirst()).contains("Public key verification failed");
    }

    @Test
    void statusListInvalid_throwsWithStatusListTooOld() {
        // GIVEN
        var entry = new StatusListEntry(VALID_STATUS_LIST_ENTRY_ID_FROM_ISSUER_A, UUID.randomUUID());
        when(statusListsLimitProperties.maxAge()).thenReturn(Duration.ofDays(1));

        // WHEN // THEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, StatusTestData.VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN Throw general exception
        assertThat(exception.getMessage()).contains("Provided status list resource is invalid");
        assertThat(exception.getAdditionalDetails()).hasSize(1);
        assertThat(exception.getAdditionalDetails().getFirst()).contains("Statuslist VC is too old.");
    }

    @Test
    void statusListInvalid_throwsWithStatusListNotFromSameBusinessPartner() {
        // GIVEN
        StatusListEntry entry = new StatusListEntry(VALID_STATUS_LIST_ENTRY_ID_FROM_ISSUER_A, UUID.randomUUID());

        // WHEN // THEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, StatusTestData.VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN Throw general exception
        assertThat(exception.getMessage()).contains("Provided status list resource is invalid");
        assertThat(exception.getAdditionalDetails()).hasSize(1);
        assertThat(exception.getAdditionalDetails().getFirst()).contains(
            "Statuslist VC is not signed by an issuer belonging to the same business partner."
        );
    }

    @Test
    void statusListInvalid_missingTypHeader() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVcV2(entry, INVALID_SWISS_PROFILE_MISSING_TYP_HEADER)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains("typ header");
    }

    @Test
    void statusListInvalid_wrongTypHeader() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVcV2(entry, INVALID_SWISS_PROFILE_WRONG_TYP_HEADER)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains("typ header");
    }

    @Test
    void statusListInvalid_missingProfileVersion() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVcV2(entry, INVALID_SWISS_PROFILE_MISSING_PROFILE_VERSION)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains("profile_version");
    }

    @Test
    void statusListInvalid_wrongProfileVersion() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVcV2(entry, INVALID_SWISS_PROFILE_WRONG_PROFILE_VERSION)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains("profile_version");
    }

    @Test
    void statusListInvalid_missingExpClaim() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());
        doNothing().when(statusListValidator).checkStatusListCryptoIntegrity(any());

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVcV2(entry, INVALID_SWISS_PROFILE_MISSING_EXP_CLAIM)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains("exp claim");
    }

    @Test
    void statusListInvalid_olderThanStoredMetadata() throws Exception {
        // GIVEN
        var metadata = StatusListJwtMetadataParser.parse(SignedJWT.parse(VALID_SWISS_PROFILE_STATUS_LIST_VC));
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());
        entry.recordInitialUpload(metadata.issuedAt().plusSeconds(1), metadata.issuerIdentifierEntryId());
        doNothing().when(statusListValidator).checkStatusListCryptoIntegrity(any());
        doNothing().when(statusListValidator).checkStatusListIsNewlyCreated(any());
        doNothing().when(statusListValidator).checkDecompressedStatusList(any());

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVcV2(entry, VALID_SWISS_PROFILE_STATUS_LIST_VC)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains("Status list is older than last upload");
    }

    @Test
    void statusListValid_newerThanStoredMetadata() throws Exception {
        // GIVEN
        var metadata = StatusListJwtMetadataParser.parse(SignedJWT.parse(VALID_SWISS_PROFILE_STATUS_LIST_VC));
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());
        entry.recordInitialUpload(metadata.issuedAt().minusSeconds(1), metadata.issuerIdentifierEntryId());
        doNothing().when(statusListValidator).checkStatusListCryptoIntegrity(any());
        doNothing().when(statusListValidator).checkStatusListIsNewlyCreated(any());
        doNothing().when(statusListValidator).checkDecompressedStatusList(any());

        // WHEN
        var result = assertDoesNotThrow(() ->
            statusListValidator.validateStatusListVcV2(entry, VALID_SWISS_PROFILE_STATUS_LIST_VC)
        );

        // THEN
        assertThat(result).isEqualTo(metadata);
    }

    @Test
    void statusListInvalid_failsClosedWhenStoredMetadataIsMissing() {
        // GIVEN an already uploaded entry without stored metadata
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var entry = repos.statusListEntry.saveAndFlush(new StatusListEntry(UUID.randomUUID(), partnerId));
        jdbcTemplate.update(
            "UPDATE status_list_entry SET upload_count = 1 WHERE status_registry_entry_id = ?",
            entry.getStatusRegistryEntryId()
        );
        testEntityManager.clear();
        var reloadedEntry = repos.statusListEntry.findById(entry.getStatusRegistryEntryId()).orElseThrow();

        // WHEN
        var exception = assertThrows(IllegalStateException.class, () ->
            statusListValidator.validateStatusListVc(reloadedEntry, VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN
        assertThat(exception.getMessage()).contains("Stored status list metadata");
    }

    @Test
    void statusListInvalid_issuerDoesNotMatchStoredMetadata() {
        // GIVEN an already uploaded entry from issuer B
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());
        entry.recordInitialUpload(java.time.Instant.now(), DID_ENTRY_ID_FROM_ISSUER_B);

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains(
            "Statuslist VC issuer does not match the issuer of the already uploaded statuslist."
        );
    }

    @Test
    void statusListInvalid_oversizedDecompressedLst() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());
        doNothing().when(statusListValidator).checkStatusListCryptoIntegrity(any());

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVcV2(entry, INVALID_SWISS_PROFILE_OVERSIZED_DECOMPRESSED_LST)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains("size limit");
    }
}
