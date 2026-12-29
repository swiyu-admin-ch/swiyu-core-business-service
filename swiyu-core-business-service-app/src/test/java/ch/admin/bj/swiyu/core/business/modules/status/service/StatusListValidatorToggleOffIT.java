package ch.admin.bj.swiyu.core.business.modules.status.service;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerDefault;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;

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
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.registry.identifier.IdentifierRegistryConfig;
import ch.admin.bj.swiyu.registry.identifier.domain.DidEntityRepository;
import ch.admin.bj.swiyu.registry.identifier.domain.IdentifierDatastoreEntityRepository;
import ch.admin.bj.swiyu.registry.status.StatusRegistryConfig;
import ch.admin.bj.swiyu.registry.status.service.StatusListRegistryService;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Covers the default-off validation path that still loads the previous status list from the status registry.
 */
@DataJpaTest
@ActiveProfiles("test")
@TestPropertySource(properties = "features.EIDARTFE_7688_STATUS_WRITE_OPTIMIZATION=false")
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
class StatusListValidatorToggleOffIT {

    @MockitoSpyBean
    StatusListsLimitProperties statusListsLimitProperties;

    @MockitoBean
    EmailCommandPublisher emailCommandPublisher;

    @MockitoBean
    BusinessPartnerService businessPartnerService;

    @MockitoSpyBean
    StatusListValidator statusListValidator;

    @Autowired
    TestRepositories repos;

    @Autowired
    StatusListRegistryService statusListRegistryService;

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
    }

    @Test
    void statusListInvalid_olderThanOldStatusList() throws Exception {
        // GIVEN an old status list in the registry with a later iat than the new upload
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var issuedAt = StatusListJwtMetadataParser.parse(
            SignedJWT.parse(VALID_SWISS_PROFILE_STATUS_LIST_VC)
        ).issuedAt();
        var oldVc = withIssuedAt(VALID_SWISS_PROFILE_STATUS_LIST_VC, issuedAt.plusSeconds(60));
        var entry = createUploadedEntry(partnerId, oldVc);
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
    void statusListInvalid_issuerDoesNotMatchOldStatusList() {
        // GIVEN an old status list from issuer B in the registry
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var entry = createUploadedEntry(partnerId, VALID_STATUS_LIST_VC_FROM_ISSUER_B);

        // WHEN validating a status list from issuer A
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains(
            "Statuslist VC issuer does not match the issuer of the already uploaded statuslist."
        );
    }

    @Test
    void statusListInvalid_oldStatusListMissingInRegistry() {
        // GIVEN an uploaded entry whose old status list is not in the registry
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var entry = createUploadedEntry(partnerId, null);

        // WHEN
        var exception = assertThrows(StatusListValidationFailedException.class, () ->
            statusListValidator.validateStatusListVc(entry, VALID_STATUS_LIST_VC_FROM_ISSUER_A)
        );

        // THEN
        assertThat(exception.getAdditionalDetails().getFirst()).contains("Old statuslist VC could not be resolved.");
    }

    @Test
    void statusListValid_sameIssuerAsOldStatusList() {
        // GIVEN an old status list from issuer A in the registry
        var partnerId = repos.businessPartner.save(businessPartnerDefault()).getId();
        var entry = createUploadedEntry(partnerId, VALID_STATUS_LIST_VC_FROM_ISSUER_A);

        // WHEN / THEN
        assertDoesNotThrow(() -> statusListValidator.validateStatusListVc(entry, VALID_STATUS_LIST_VC_FROM_ISSUER_A));
    }

    private StatusListEntry createUploadedEntry(UUID partnerId, String oldStatusListVc) {
        var statusRegistryEntryId = statusListRegistryService.createDatastoreEntry().id();
        var entry = repos.statusListEntry.saveAndFlush(new StatusListEntry(statusRegistryEntryId, partnerId));
        jdbcTemplate.update(
            "UPDATE status_list_entry SET upload_count = 1 WHERE status_registry_entry_id = ?",
            statusRegistryEntryId
        );
        if (oldStatusListVc != null) {
            statusListRegistryService.publishStatusList(statusRegistryEntryId, oldStatusListVc);
        }
        testEntityManager.clear();
        return repos.statusListEntry.findById(entry.getStatusRegistryEntryId()).orElseThrow();
    }

    private static String withIssuedAt(String jwt, java.time.Instant issuedAt) {
        var parts = jwt.split("\\.");
        var payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        var updatedPayload = payload.replaceFirst("\"iat\":\\d+", "\"iat\":" + issuedAt.getEpochSecond());
        var encodedPayload = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(updatedPayload.getBytes(StandardCharsets.UTF_8));
        return parts[0] + "." + encodedPayload + "." + parts[2];
    }
}
