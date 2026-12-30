package ch.admin.bj.swiyu.core.business.modules.status.infrastructure.web;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.DEFAULT_ENTITY;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.DEFAULT_ENTITY_S;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.ENTITY_B;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.ENTITY_B_S;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher;
import ch.admin.bj.swiyu.core.business.common.audit.AuditTrigger;
import ch.admin.bj.swiyu.core.business.common.features.FeaturesProperties;
import ch.admin.bj.swiyu.core.business.modules.identifier.domain.IdentifierEntry;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListDatastoreStatusDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryMetadataDto;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntryRepository;
import ch.admin.bj.swiyu.core.business.modules.status.service.StatusListEntryService;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.publisher.DomainEventPublisher;
import ch.admin.bj.swiyu.core.business.test.RestResponsePage;
import ch.admin.bj.swiyu.core.business.test.StatusTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.WithExtendedJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.registry.status.domain.StatusListDatastoreEntityRepository;
import ch.admin.bj.swiyu.registry.status.service.StatusListRegistryService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * The DevOps hard-delete endpoint (EID-7688) permanently removes a status list entry and its status list
 * registry data, keeping the business partner.
 */
@ActiveProfiles("test")
@AutoConfigureMockMvc
@SpringBootTest
@EmbeddedKafka
@WithAllTestContainerInitializers
@Sql(executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD, scripts = "/delete_business_entities.sql")
@Sql(executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD, scripts = "/insert_test_business_entities.sql")
class StatusInternalDevopsControllerIT {

    static final String BASE_URL = "/api/v1/internal/devops/status";

    static final String ISSUER = "http://localhost/auth";

    /** The trigger the token yields: its default subject and the issuer above. */
    static final AuditTrigger TRIGGER = new AuditTrigger.User("subject", ISSUER);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    StatusListEntryService statusListEntryService;

    @Autowired
    FeaturesProperties featuresProperties;

    @Autowired
    TestRepositories repos;

    @Autowired
    StatusListEntryRepository statusListEntryRepository;

    @Autowired
    StatusListRegistryService statusListRegistryService;

    @Autowired
    StatusListDatastoreEntityRepository statusListDatastoreEntityRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    DomainEventPublisher domainEventPublisher;

    @MockitoBean
    AuditPublisher auditPublisher;

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#read")
    void getPagedStatusListEntryMetadata_returnsPageAcrossPartners() throws Exception {
        // GIVEN three entries across two partners
        var entryA = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        var entryB = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        var entryC = statusListEntryService.createStatusListEntry(ENTITY_B).id();

        // WHEN requesting two pages of size 2
        var firstPage = getMetadataPage("?page=0&size=2&sort=statusRegistryEntryId,asc");
        var secondPage = getMetadataPage("?page=1&size=2&sort=statusRegistryEntryId,asc");

        // THEN pagination metadata and content across partners
        assertThat(firstPage.getMetadata().totalElements()).isEqualTo(3);
        assertThat(firstPage.getMetadata().totalPages()).isEqualTo(2);
        assertThat(firstPage.getContent()).hasSize(2);
        assertThat(secondPage.getContent()).hasSize(1);
        var allMetadata = new ArrayList<>(firstPage.getContent());
        allMetadata.addAll(secondPage.getContent());
        assertThat(allMetadata)
            .extracting(StatusListEntryMetadataDto::statusRegistryEntryId)
            .containsExactlyInAnyOrder(entryA, entryB, entryC);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#read")
    void getPagedStatusListEntryMetadata_returnsManagementAndRegistryMetadata() throws Exception {
        // GIVEN a published entry and an entry without registry data
        var publishedEntryId = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        statusListRegistryService.publishStatusList(
            publishedEntryId,
            StatusTestData.VALID_STATUS_LIST_VC_FROM_ISSUER_A
        );
        var missingRegistryEntryId = statusListEntryService.createStatusListEntry(ENTITY_B).id();
        statusListRegistryService.hardDelete(List.of(missingRegistryEntryId));

        // WHEN
        var result = getMetadataPage("?size=10");

        // THEN
        assertThat(result.getContent()).hasSize(2);
        var published = metadataOf(result.getContent(), publishedEntryId);
        assertThat(published.businessEntityId()).isEqualTo(DEFAULT_ENTITY);
        assertThat(published.createdAt()).isNotNull();
        assertThat(published.lastModifiedAt()).isNotNull();
        assertThat(published.registry()).isNotNull();
        assertThat(published.registry().status()).isEqualTo(StatusListDatastoreStatusDto.ACTIVE);
        assertThat(published.registry().vcs().getFirst().isConfigured()).isTrue();
        var missing = metadataOf(result.getContent(), missingRegistryEntryId);
        assertThat(missing.businessEntityId()).isEqualTo(ENTITY_B);
        assertThat(missing.registry()).isNull();
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#read")
    void getPagedStatusListEntryMetadata_defaultsToCreatedAtDescAndMapsLastModifiedAtSort() throws Exception {
        // GIVEN three entries with distinct createdAt and lastModifiedAt timestamps
        var oldest = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        var middle = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        var newest = statusListEntryService.createStatusListEntry(ENTITY_B).id();
        setAuditTimestamps(oldest, "2026-01-01T00:00:00Z", "2026-01-03T00:00:00Z");
        setAuditTimestamps(middle, "2026-01-02T00:00:00Z", "2026-01-02T00:00:00Z");
        setAuditTimestamps(newest, "2026-01-03T00:00:00Z", "2026-01-01T00:00:00Z");

        // WHEN default sort (createdAt DESC)
        var defaultSorted = getMetadataPage("?size=10");

        // THEN
        assertThat(defaultSorted.getContent())
            .extracting(StatusListEntryMetadataDto::statusRegistryEntryId)
            .containsExactly(newest, middle, oldest);

        // WHEN sorting by lastModifiedAt DESC (remaps to auditMetadata.lastModifiedAt)
        var lastModifiedSorted = getMetadataPage("?size=10&sort=lastModifiedAt,desc");

        // THEN
        assertThat(lastModifiedSorted.getContent())
            .extracting(StatusListEntryMetadataDto::statusRegistryEntryId)
            .containsExactly(oldest, middle, newest);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#read")
    void getPagedStatusListEntryMetadata_nonSortableField_returnsInvalidPagination() throws Exception {
        // WHEN / THEN sort=registry is not an entity path and must be rejected as invalid pagination
        mockMvc
            .perform(get(BASE_URL + "/status-list-entries").param("sort", "registry"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("invalid_pagination"));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#write")
    void getPagedStatusListEntryMetadata_withoutReadRole_isForbidden() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/status-list-entries")).andExpect(status().isForbidden());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, bpRoles = { DEFAULT_ENTITY_S + " = ti_@status_#read" })
    void getPagedStatusListEntryMetadata_withOnlySinglePartnerRole_isForbidden() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/status-list-entries")).andExpect(status().isForbidden());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#read")
    void getStatusListEntryMetadata_returnsManagementAndRegistryMetadata() throws Exception {
        // GIVEN an uploaded status list with metadata in core and data in the status registry
        var entryId = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        statusListRegistryService.publishStatusList(entryId, StatusTestData.VALID_STATUS_LIST_VC_FROM_ISSUER_A);
        var issuerIdentifierEntryId = UUID.randomUUID();
        repos.identifierEntry.saveAndFlush(new IdentifierEntry(issuerIdentifierEntryId, DEFAULT_ENTITY));
        var entry = statusListEntryRepository.findById(entryId).orElseThrow();
        entry.recordInitialUpload(Instant.ofEpochSecond(1747392354L), issuerIdentifierEntryId);
        statusListEntryRepository.saveAndFlush(entry);

        // WHEN
        var result = objectMapper.readValue(
            mockMvc
                .perform(get(BASE_URL + "/status-list-entries/" + entryId))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            StatusListEntryMetadataDto.class
        );

        // THEN management metadata
        assertThat(result.statusRegistryEntryId()).isEqualTo(entryId);
        assertThat(result.businessEntityId()).isEqualTo(DEFAULT_ENTITY);
        assertThat(result.uploadCount()).isEqualTo(1);
        assertThat(result.currentStatusListJwtMetadata()).isNotNull();
        assertThat(result.currentStatusListJwtMetadata().issuedAt()).isEqualTo(Instant.ofEpochSecond(1747392354L));
        assertThat(result.currentStatusListJwtMetadata().issuerIdentifierEntryId()).isEqualTo(issuerIdentifierEntryId);
        assertThat(result.createdAt()).isNotNull();
        assertThat(result.lastModifiedAt()).isNotNull();
        // THEN registry metadata
        assertThat(result.registry()).isNotNull();
        assertThat(result.registry().id()).isEqualTo(entryId);
        assertThat(result.registry().status()).isEqualTo(StatusListDatastoreStatusDto.ACTIVE);
        assertThat(result.registry().createdAt()).isNotNull();
        assertThat(result.registry().lastModifiedAt()).isNotNull();
        assertThat(result.registry().vcs()).hasSize(1);
        var vcMetadata = result.registry().vcs().getFirst();
        assertThat(vcMetadata.vcType()).isEqualTo("TokenStatusListJWT");
        assertThat(vcMetadata.isConfigured()).isTrue();
        assertThat(vcMetadata.readUri()).isEqualTo("TEST.DATAURL/%s.jwt".formatted(entryId));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#read")
    void getStatusListEntryMetadata_missingRegistryEntry_returnsNullRegistry() throws Exception {
        // GIVEN a management entry without a status list registry entry
        var entryId = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        statusListRegistryService.hardDelete(List.of(entryId));

        // WHEN
        var result = objectMapper.readValue(
            mockMvc
                .perform(get(BASE_URL + "/status-list-entries/" + entryId))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            StatusListEntryMetadataDto.class
        );

        // THEN management metadata is returned and the registry metadata is null
        assertThat(result.statusRegistryEntryId()).isEqualTo(entryId);
        assertThat(result.businessEntityId()).isEqualTo(DEFAULT_ENTITY);
        assertThat(result.uploadCount()).isZero();
        assertThat(result.currentStatusListJwtMetadata()).isNull();
        assertThat(result.registry()).isNull();
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#read")
    void getStatusListEntryMetadata_unknownEntry_returnsNotFound() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/status-list-entries/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#write")
    void getStatusListEntryMetadata_withoutReadRole_isForbidden() throws Exception {
        // GIVEN
        var entryId = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/status-list-entries/" + entryId)).andExpect(status().isForbidden());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, bpRoles = { DEFAULT_ENTITY_S + " = ti_@status_#read" })
    void getStatusListEntryMetadata_withOnlySinglePartnerRole_isForbidden() throws Exception {
        // GIVEN
        var entryId = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/status-list-entries/" + entryId)).andExpect(status().isForbidden());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#delete")
    void hardDeleteStatusListEntry_deletesEntryAndRegistryData() throws Exception {
        // GIVEN an entry of a non-default partner
        var entryId = statusListEntryService.createStatusListEntry(ENTITY_B).id();
        statusListRegistryService.publishStatusList(entryId, StatusTestData.VALID_STATUS_LIST_VC_FROM_ISSUER_A);

        // WHEN
        mockMvc.perform(delete(BASE_URL + "/status-list-entries/" + entryId)).andExpect(status().isNoContent());

        // THEN the audit event carries the deleted entry's own business partner id
        assertThat(statusListEntryRepository.findById(entryId)).isEmpty();
        assertThat(statusListDatastoreEntityRepository.findById(entryId)).isEmpty();
        verify(auditPublisher).statusListEntryDeleted(
            eq(entryId.toString()),
            eq("0"),
            eq(ENTITY_B_S),
            anyString(),
            eq(StatusTestData.VALID_STATUS_LIST_VC_FROM_ISSUER_A),
            eq(TRIGGER)
        );
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#delete")
    void hardDeleteStatusListEntry_featureDisabled_returnsNotFoundAndDeletesNothing() throws Exception {
        // GIVEN an existing status list and the delete feature disabled
        var entryId = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        reset(auditPublisher);
        var previousFlag = featuresProperties.getDevopsStatusListDelete();
        featuresProperties.setDevopsStatusListDelete(false);
        try {
            // WHEN
            mockMvc.perform(delete(BASE_URL + "/status-list-entries/" + entryId)).andExpect(status().isNotFound());
        } finally {
            featuresProperties.setDevopsStatusListDelete(previousFlag);
        }

        // THEN nothing was deleted or audited
        assertThat(statusListEntryRepository.findById(entryId)).isPresent();
        assertThat(statusListDatastoreEntityRepository.findById(entryId)).isPresent();
        verifyNoInteractions(auditPublisher);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#delete")
    void hardDeleteStatusListEntry_unknownEntry_isIdempotent() throws Exception {
        // GIVEN an entry that does not exist
        var unknownEntryId = UUID.randomUUID();

        // WHEN / THEN deleting it succeeds without auditing anything
        mockMvc.perform(delete(BASE_URL + "/status-list-entries/" + unknownEntryId)).andExpect(status().isNoContent());
        verifyNoInteractions(auditPublisher);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, userRoles = "ti_@status_#write")
    void hardDeleteStatusListEntry_withoutDeleteRole_isForbidden() throws Exception {
        // GIVEN
        var entryId = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        reset(auditPublisher);

        // WHEN / THEN
        mockMvc.perform(delete(BASE_URL + "/status-list-entries/" + entryId)).andExpect(status().isForbidden());
        assertThat(statusListEntryRepository.findById(entryId)).isPresent();
        verifyNoInteractions(auditPublisher);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(issuer = ISSUER, bpRoles = { DEFAULT_ENTITY_S + " = ti_@status_#delete" })
    void hardDeleteStatusListEntry_withOnlySinglePartnerRole_isForbidden() throws Exception {
        // GIVEN
        var entryId = statusListEntryService.createStatusListEntry(DEFAULT_ENTITY).id();
        reset(auditPublisher);

        // WHEN / THEN
        mockMvc.perform(delete(BASE_URL + "/status-list-entries/" + entryId)).andExpect(status().isForbidden());
        assertThat(statusListEntryRepository.findById(entryId)).isPresent();
        verifyNoInteractions(auditPublisher);
    }

    private void setAuditTimestamps(UUID entryId, String createdAt, String lastModifiedAt) {
        jdbcTemplate.update(
            """
            UPDATE status_list_entry
            SET created_at = ?,
                last_modified_at = ?
            WHERE status_registry_entry_id = ?
            """,
            Timestamp.from(Instant.parse(createdAt)),
            Timestamp.from(Instant.parse(lastModifiedAt)),
            entryId
        );
    }

    private RestResponsePage<StatusListEntryMetadataDto> getMetadataPage(String query) throws Exception {
        return objectMapper.readValue(
            mockMvc
                .perform(get(BASE_URL + "/status-list-entries" + query))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            new TypeReference<RestResponsePage<StatusListEntryMetadataDto>>() {}
        );
    }

    private static StatusListEntryMetadataDto metadataOf(
        List<StatusListEntryMetadataDto> metadata,
        UUID statusRegistryEntryId
    ) {
        return metadata
            .stream()
            .filter(entry -> entry.statusRegistryEntryId().equals(statusRegistryEntryId))
            .findFirst()
            .orElseThrow();
    }
}
