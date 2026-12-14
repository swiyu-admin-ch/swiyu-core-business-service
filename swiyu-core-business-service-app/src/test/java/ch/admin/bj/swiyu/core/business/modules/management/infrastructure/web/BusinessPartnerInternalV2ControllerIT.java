package ch.admin.bj.swiyu.core.business.modules.management.infrastructure.web;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.insertTestBusinessPartners;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.api.AddressDto;
import ch.admin.bj.swiyu.core.business.common.api.BusinessPartnerTypeDto;
import ch.admin.bj.swiyu.core.business.common.api.ContactDto;
import ch.admin.bj.swiyu.core.business.common.api.LanguageDto;
import ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher;
import ch.admin.bj.swiyu.core.business.common.service.LocalizedMapUtil;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryService;
import ch.admin.bj.swiyu.core.business.modules.management.api.BusinessPartnerDto;
import ch.admin.bj.swiyu.core.business.modules.management.api.CreatePartnerDto;
import ch.admin.bj.swiyu.core.business.modules.management.domain.pams.PamsClient;
import ch.admin.bj.swiyu.core.business.modules.status.service.StatusListEntryService;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.publisher.DomainEventPublisher;
import ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData;
import ch.admin.bj.swiyu.core.business.test.RestResponsePage;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * For JeapAuthanticationToken see the <a href="https://bitbucket.bit.admin.ch/projects/JEAP/repos/jeap-spring-boot-starters/browse/jeap-spring-boot-security-starter-test"> README examples</a>
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@WithAllTestContainerInitializers
@MockitoBean(types = AuditPublisher.class)
class BusinessPartnerInternalV2ControllerIT {

    static final String BUSINESS_PARTNER_MANAGEMENT_BASE_URL = "/api/v2/internal/management/business-partners/";
    static final String ALLOW_HARD_DELETE_PATH = "/allow-hard-delete";
    static final String LOCK_HARD_DELETE_BODY = "{\"hardDeleteAllowed\": false}";
    static final String ARM_HARD_DELETE_BODY = "{\"hardDeleteAllowed\": true}";
    static final String DELETE_ROLE = "ti_@businesspartner_#delete";

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    PamsClient pamsClient;

    @MockitoBean
    DomainEventPublisher domainEventPublisher;

    @MockitoBean
    IdentifierEntryService identifierEntryService;

    @MockitoBean
    StatusListEntryService statusListEntryService;

    @Autowired
    TestRepositories repos;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_newUser_thenSuccess() throws Exception {
        Mockito.when(identifierEntryService.createIdentifierEntry(Mockito.any())).thenReturn(null);

        var response = callCreateBusinessPartner();
        assertThat(response.getResponse().getStatus()).isEqualTo(HttpStatus.CREATED.value());
        var businessPartnerDto = toBusinessPartnerDto(response.getResponse().getContentAsString());
        assertThat(businessPartnerDto).isNotNull();
        assertThat(businessPartnerDto.provisioned()).isTrue();
        assertThat(businessPartnerDto.hardDeleteAllowed()).isTrue();
        var partnerId = businessPartnerDto.id();
        assertThat(repos.businessPartner.findById(partnerId).orElseThrow().getPayedForDidSlots()).isEqualTo(1);
        Mockito.verify(identifierEntryService).createIdentifierEntry(partnerId);
        Mockito.verify(domainEventPublisher).publishTiBusinessPartnerUpdatedEvent(
            Mockito.argThat(event -> event.getPayload().getBusinessPartnerId().equals(partnerId))
        );
        // EID-6618: contact first/last name and correspondence language are persisted from the nested contact
        assertThat(businessPartnerDto.contact()).isNotNull();
        assertThat(businessPartnerDto.contact().firstName()).isEqualTo("John");
        assertThat(businessPartnerDto.contact().lastName()).isEqualTo("Doe");
        assertThat(businessPartnerDto.contact().correspondingLanguage()).isEqualTo(LanguageDto.DE);
    }

    @Test
    @WithJeapAuthenticationToken(bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@businesspartner_#write")
    void testCreateBusinessPartner_governmentalType_thenFailure() throws Exception {
        Mockito.when(identifierEntryService.createIdentifierEntry(Mockito.any())).thenReturn(null);

        callCreateBusinessPartner("Hello World", "test@test.local", BusinessPartnerTypeDto.GOVERNMENTAL_INSTITUTION)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.errorCode").value("resource_forbidden"));
    }

    @Test
    @Sql(executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD, scripts = "/delete_business_entities.sql")
    @WithJeapAuthenticationToken(bpRoles = "40f377d5-cd11-458a-944b-0c4f73f2ddaa = ti_@businesspartner_#write")
    void testCreateBusinessPartner_governmentalType_thenSuccess() throws Exception {
        Mockito.when(identifierEntryService.createIdentifierEntry(Mockito.any())).thenReturn(null);
        var response = callCreateBusinessPartner(
            "Hello World",
            "test@test.local",
            BusinessPartnerTypeDto.GOVERNMENTAL_INSTITUTION
        )
            .andExpect(status().isCreated())
            .andReturn();
        var businessPartnerDto = toBusinessPartnerDto(response.getResponse().getContentAsString());
        assertThat(businessPartnerDto).isNotNull();
        assertThat(businessPartnerDto.hardDeleteAllowed()).isFalse();
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_newUser_longName_thenBadRequest() throws Exception {
        callCreateBusinessPartner(
            "Lorem ipsum dolor sit amet, consectetur adipiscing elit. Maecenas elementum, lectus sed rhoncus semper, libero arcu suscipit nibh, id cursus tortor",
            "lorem.ipsum@example.com",
            BusinessPartnerTypeDto.BUSINESS
        ).andExpect(status().isBadRequest());
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_validation_longName_containsFieldError() throws Exception {
        callCreateBusinessPartner(
            "Lorem ipsum dolor sit amet, consectetur adipiscing elit. Maecenas elementum XXXXXXXXXXXX",
            "lorem.ipsum@example.com",
            BusinessPartnerTypeDto.BUSINESS
        )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("data_invalid"))
            .andExpect(jsonPath("$.message").value("Validation failed"))
            .andExpect(jsonPath("$.additionalDetails[0]").value("name: size must be between 0 and 45"));
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_validation_blankName_containsFieldError() throws Exception {
        callCreateBusinessPartner("   ", "valid@example.com", BusinessPartnerTypeDto.BUSINESS)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("data_invalid"))
            .andExpect(jsonPath("$.additionalDetails").isArray())
            .andExpect(jsonPath("$.additionalDetails", hasItem(containsString("name:"))));
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_validation_invalidPhone_containsFieldError() throws Exception {
        mockMvc
            .perform(
                MockMvcRequestBuilders.post(BUSINESS_PARTNER_MANAGEMENT_BASE_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            new CreatePartnerDto(
                                "Valid Name",
                                BusinessPartnerTypeDto.BUSINESS,
                                null,
                                new AddressDto("Some Street", "Zurich", "8000", "Switzerland"),
                                ContactDto.builder()
                                    .firstName("John")
                                    .lastName("Doe")
                                    .email("valid@example.com")
                                    .phone("not-a-phone-number")
                                    .correspondingLanguage(LanguageDto.DE)
                                    .build()
                            )
                        )
                    )
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("data_invalid"))
            .andExpect(jsonPath("$.additionalDetails", hasItem(containsString("contact.phone:"))));
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_validation_invalidEmail_containsFieldError() throws Exception {
        callCreateBusinessPartner("Valid Name", "not-an-email", BusinessPartnerTypeDto.BUSINESS)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("data_invalid"))
            .andExpect(jsonPath("$.additionalDetails", hasItem(containsString("contact.email:"))));
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_validation_invalidUid_containsFieldError() throws Exception {
        mockMvc
            .perform(
                MockMvcRequestBuilders.post(BUSINESS_PARTNER_MANAGEMENT_BASE_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            new CreatePartnerDto(
                                "Valid Name",
                                BusinessPartnerTypeDto.BUSINESS,
                                "INVALID-UID",
                                new AddressDto("Some Street", "Zurich", "8000", "Switzerland"),
                                ContactDto.builder()
                                    .firstName("John")
                                    .lastName("Doe")
                                    .email("valid@example.com")
                                    .phone("+41791122334")
                                    .correspondingLanguage(LanguageDto.DE)
                                    .build()
                            )
                        )
                    )
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("data_invalid"))
            .andExpect(jsonPath("$.additionalDetails", hasItem(containsString("uid:"))));
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_validation_invalidZip_containsFieldError() throws Exception {
        mockMvc
            .perform(
                MockMvcRequestBuilders.post(BUSINESS_PARTNER_MANAGEMENT_BASE_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            new CreatePartnerDto(
                                "Valid Name",
                                BusinessPartnerTypeDto.BUSINESS,
                                null,
                                new AddressDto("Some Street", "Zurich", "99999", "Switzerland"),
                                ContactDto.builder()
                                    .firstName("John")
                                    .lastName("Doe")
                                    .email("valid@example.com")
                                    .phone("+41791122334")
                                    .correspondingLanguage(LanguageDto.DE)
                                    .build()
                            )
                        )
                    )
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("data_invalid"))
            .andExpect(jsonPath("$.additionalDetails", hasItem(containsString("address.postalCode:"))));
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_validation_multipleErrors_allFieldsReported() throws Exception {
        mockMvc
            .perform(
                MockMvcRequestBuilders.post(BUSINESS_PARTNER_MANAGEMENT_BASE_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            new CreatePartnerDto(
                                "",
                                BusinessPartnerTypeDto.BUSINESS,
                                null,
                                new AddressDto(null, "", "bad-zip", null),
                                ContactDto.builder()
                                    .firstName("")
                                    .lastName("")
                                    .email("bad-email")
                                    .phone("bad-phone")
                                    .correspondingLanguage(null)
                                    .build()
                            )
                        )
                    )
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("data_invalid"))
            .andExpect(jsonPath("$.additionalDetails").isArray())
            .andExpect(jsonPath("$.additionalDetails.length()").value(greaterThan(1)));
    }

    @Test
    @WithJeapAuthenticationToken
    void testCreateBusinessPartner_newUser_specialCharacters_thenBadRequest() throws Exception {
        callCreateBusinessPartner("Hello\u007FWorld", "utf8@example.com", BusinessPartnerTypeDto.BUSINESS).andExpect(
            status().isBadRequest()
        );
    }

    @Test
    @WithJeapAuthenticationToken(bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@businesspartner_#read")
    void testGetBusinessPartners_thenSuccess() throws Exception {
        // GIVEN
        insertTestBusinessPartners(repos.businessPartner);
        repos.businessPartner.flush();
        // THEN
        var businessEntities = objectMapper.readValue(
            mockMvc
                .perform(MockMvcRequestBuilders.get(BUSINESS_PARTNER_MANAGEMENT_BASE_URL))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            new TypeReference<RestResponsePage<BusinessPartnerDto>>() {}
        );
        // THEN
        assertThat(businessEntities.getMetadata().totalElements()).isEqualTo(1);
        assertThat(businessEntities.getContent()).hasSize(1);
        var dbInsertedBusinessPartner = businessEntities.getContent().getFirst();
        assertThat(dbInsertedBusinessPartner.id()).isEqualTo(UUID.fromString("deadbeef-0000-0000-0000-000000000000"));
        assertThat(LocalizedMapUtil.getDefaultValue(dbInsertedBusinessPartner.entityName())).isEqualTo(
            "Hello World AG"
        );
    }

    @Test
    @WithJeapAuthenticationToken(userRoles = "ti_@businesspartner_#read")
    void testGetBusinessPartners_WithAccessToAllPartners_thenSuccess() throws Exception {
        // GIVEN
        insertTestBusinessPartners(repos.businessPartner);
        repos.businessPartner.flush();
        // THEN
        var businessEntities = objectMapper.readValue(
            mockMvc
                .perform(MockMvcRequestBuilders.get(BUSINESS_PARTNER_MANAGEMENT_BASE_URL))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            new TypeReference<RestResponsePage<BusinessPartnerDto>>() {}
        );
        // THEN
        assertThat(businessEntities.getMetadata().totalElements()).isEqualTo(3);
    }

    @Test
    @WithJeapAuthenticationToken(
        bpRoles = {
            "deadbeef-0000-0000-0000-000000000000 = ti_@businesspartner_#read",
            "deadbeef-deaf-0000-0000-000000000000 = ti_@businesspartner_#read",
            "otherbp = otherRole",
        }
    )
    void testGetBusinessPartner_multi_thenSuccess() throws Exception {
        // GIVEN
        insertTestBusinessPartners(repos.businessPartner);
        repos.businessPartner.flush();
        // THEN
        var businessEntitiesPage = objectMapper.readValue(
            mockMvc
                .perform(MockMvcRequestBuilders.get(BUSINESS_PARTNER_MANAGEMENT_BASE_URL))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            new TypeReference<RestResponsePage<BusinessPartnerDto>>() {}
        );
        assertThat(businessEntitiesPage.getMetadata().totalElements()).isEqualTo(2);
        businessEntitiesPage
            .getContent()
            .forEach(businessPartner ->
                assertThat(businessPartner.id()).isIn(
                    UUID.fromString("deadbeef-0000-0000-0000-000000000000"),
                    UUID.fromString("deadbeef-deaf-0000-0000-000000000000")
                )
            );
    }

    @Test
    @WithJeapAuthenticationToken(bpRoles = "deadbeef-aaaa-bbbb-cccc-000000000000 = ti_@businesspartner_#read")
    void testGetBusinessPartner_none_thenSuccess() throws Exception {
        // GIVEN
        insertTestBusinessPartners(repos.businessPartner);
        repos.businessPartner.flush();
        // THEN
        var businessEntities = objectMapper.readValue(
            mockMvc
                .perform(MockMvcRequestBuilders.get(BUSINESS_PARTNER_MANAGEMENT_BASE_URL))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            new TypeReference<RestResponsePage<BusinessPartnerDto>>() {}
        );
        assertThat(businessEntities.getContent()).isEmpty();
        assertThat(businessEntities.getMetadata().totalElements()).isZero();
    }

    @Test
    @WithJeapAuthenticationToken
    void testGetBusinessPartner_noRole_thenIsForbidden() throws Exception {
        mockMvc
            .perform(MockMvcRequestBuilders.get(BUSINESS_PARTNER_MANAGEMENT_BASE_URL))
            .andExpect(status().isForbidden());
    }

    @Test
    @WithJeapAuthenticationToken(bpRoles = BusinessEntityTestData.ENTITY_A_S + " = ti_@businesspartner_#read")
    void testGetBusinessPartner_byId_thenSuccess() throws Exception {
        // GIVEN
        insertTestBusinessPartners(repos.businessPartner);
        repos.businessPartner.flush();
        // THEN
        var businessPartnerDto = objectMapper.readValue(
            mockMvc
                .perform(
                    MockMvcRequestBuilders.get(BUSINESS_PARTNER_MANAGEMENT_BASE_URL + BusinessEntityTestData.ENTITY_A_S)
                )
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            BusinessPartnerDto.class
        );
        assertThat(businessPartnerDto.id()).isEqualTo(UUID.fromString(BusinessEntityTestData.ENTITY_A_S));
        assertThat(LocalizedMapUtil.getDefaultValue(businessPartnerDto.entityName())).isEqualTo("Hello World AG");
    }

    @Test
    @WithJeapAuthenticationToken(bpRoles = "deadbeef-aaaa-bbbb-cccc-000000000000 = ti_@businesspartner_#read")
    void testGetBusinessPartner_byId_wrongPartner_thenForbidden() throws Exception {
        // GIVEN
        insertTestBusinessPartners(repos.businessPartner);
        repos.businessPartner.flush();

        // WHEN user tries to access a partner they do not manage (deadbeef-0000...)
        // THEN they should get Not Found (to hide existence) or Forbidden.
        // The controller throws ResourceNotFoundException, which typically maps to 404 but mapped to 400 by RestExceptionHandler.
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(
                    BUSINESS_PARTNER_MANAGEMENT_BASE_URL + "deadbeef-0000-0000-0000-000000000000"
                )
            )
            .andExpect(status().isForbidden());
    }

    private MvcResult callCreateBusinessPartner() throws Exception {
        return callCreateBusinessPartner(
            "Hello World AG",
            "hello.world@example.com",
            BusinessPartnerTypeDto.BUSINESS
        ).andReturn();
    }

    private ResultActions callCreateBusinessPartner(String name, String contactEmail, BusinessPartnerTypeDto type)
        throws Exception {
        CreatePartnerDto createBusinessPartnerDto = new CreatePartnerDto(
            name,
            type,
            null,
            new AddressDto("Some street", "Zurich", "8000", "Switzerland"),
            ContactDto.builder()
                .firstName("John")
                .lastName("Doe")
                .email(contactEmail)
                .phone("+41791122334")
                .correspondingLanguage(LanguageDto.DE)
                .build()
        );
        return mockMvc.perform(
            MockMvcRequestBuilders.post(BUSINESS_PARTNER_MANAGEMENT_BASE_URL)
                .content(objectMapper.writeValueAsString(createBusinessPartnerDto))
                .contentType(MediaType.APPLICATION_JSON)
        );
    }

    private BusinessPartnerDto toBusinessPartnerDto(String responseString) throws JacksonException {
        return objectMapper.readValue(responseString, BusinessPartnerDto.class);
    }

    @Test
    @WithJeapAuthenticationToken(userRoles = DELETE_ROLE) // global role, like the devops profile
    void allowHardDelete_locksAndArmsThePartner() throws Exception {
        var partner = repos.businessPartner.save(
            ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerOfTypeBusiness(
                java.util.UUID.randomUUID()
            )
        );

        mockMvc
            .perform(
                MockMvcRequestBuilders.put(
                    BUSINESS_PARTNER_MANAGEMENT_BASE_URL + partner.getId() + ALLOW_HARD_DELETE_PATH
                )
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content(LOCK_HARD_DELETE_BODY)
            )
            .andExpect(status().isOk())
            .andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.hardDeleteAllowed").value(
                    false
                )
            );

        mockMvc
            .perform(
                MockMvcRequestBuilders.put(
                    BUSINESS_PARTNER_MANAGEMENT_BASE_URL + partner.getId() + ALLOW_HARD_DELETE_PATH
                )
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content(ARM_HARD_DELETE_BODY)
            )
            .andExpect(status().isOk())
            .andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.hardDeleteAllowed").value(
                    true
                )
            );
    }

    @Test
    @WithJeapAuthenticationToken(userRoles = DELETE_ROLE)
    void allowHardDelete_armingAGovernmentalPartner_isBadRequest() throws Exception {
        var partner = repos.businessPartner.save(
            ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerOfTypeGov(
                java.util.UUID.randomUUID()
            )
        );

        mockMvc
            .perform(
                MockMvcRequestBuilders.put(
                    BUSINESS_PARTNER_MANAGEMENT_BASE_URL + partner.getId() + ALLOW_HARD_DELETE_PATH
                )
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content(ARM_HARD_DELETE_BODY)
            )
            .andExpect(status().isBadRequest());
    }

    /** A delete role bound to partner A must not allow toggling the safeguard of partner B. */
    @Test
    @WithJeapAuthenticationToken(bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@businesspartner_#delete")
    void allowHardDelete_withRoleForAnotherPartner_isForbidden() throws Exception {
        var otherPartner = repos.businessPartner.save(
            ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerOfTypeBusiness(
                java.util.UUID.randomUUID()
            )
        );

        mockMvc
            .perform(
                MockMvcRequestBuilders.put(
                    BUSINESS_PARTNER_MANAGEMENT_BASE_URL + otherPartner.getId() + ALLOW_HARD_DELETE_PATH
                )
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content(LOCK_HARD_DELETE_BODY)
            )
            .andExpect(status().isForbidden());
    }

    @Test
    @WithJeapAuthenticationToken(bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@businesspartner_#write")
    void allowHardDelete_withoutTheDeleteRole_isForbidden() throws Exception {
        mockMvc
            .perform(
                MockMvcRequestBuilders.put(
                    BUSINESS_PARTNER_MANAGEMENT_BASE_URL +
                        "deadbeef-0000-0000-0000-000000000000" +
                        ALLOW_HARD_DELETE_PATH
                )
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content(LOCK_HARD_DELETE_BODY)
            )
            .andExpect(status().isForbidden());
    }

    @Test
    @WithJeapAuthenticationToken(userRoles = DELETE_ROLE)
    void allowHardDelete_unknownPartner_isNotFound() throws Exception {
        mockMvc
            .perform(
                MockMvcRequestBuilders.put(
                    BUSINESS_PARTNER_MANAGEMENT_BASE_URL + java.util.UUID.randomUUID() + ALLOW_HARD_DELETE_PATH
                )
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content(LOCK_HARD_DELETE_BODY)
            )
            .andExpect(status().isNotFound());
    }
}
