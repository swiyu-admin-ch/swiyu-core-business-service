package ch.admin.bj.swiyu.core.business.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher;
import ch.admin.bj.swiyu.core.business.modules.management.domain.BusinessEntity;
import ch.admin.bj.swiyu.core.business.modules.management.domain.pams.PamsClient;
import ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.WithExtendedJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * The active-partner guard on the real endpoints: one endpoint per way the partner is resolved (path variable with the
 * annotation, request body with a SpEL expression, the base-order exception), plus the precedence of the role check. That
 * every write endpoint carries a decision is checked by ArchitectureTest.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@WithAllTestContainerInitializers
class RequireActiveBusinessPartnerIT {

    private static final String PARTNER_S = "0ebd7393-0000-4000-8000-000000000001";
    private static final UUID PARTNER = UUID.fromString(PARTNER_S);
    private static final String UNKNOWN_S = "0ebd7393-0000-4000-8000-0000000000ff";
    private static final String NOT_PROVISIONED = "partner_not_provisioned";
    private static final String ERROR_CODE = "$.errorCode";
    private static final String IDENTIFIER_ENTRIES = "/api/v1/identifier/business-entities/%s/identifier-entries/";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    TestRepositories repos;

    @MockitoBean
    PamsClient pamsClient;

    @MockitoBean
    AuditPublisher auditPublisher;

    @MockitoBean
    TransactionalOutbox transactionalOutbox;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
        var template = BusinessEntityTestData.businessPartnerOfTypeBusiness(PARTNER);
        var partner = BusinessEntity.createV3(
            PARTNER,
            template.getEntityName(),
            template.getContact(),
            template.getType(),
            template.getAddress(),
            template.getUid()
        );
        repos.businessPartner.saveAndFlush(partner);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = PARTNER_S + "=ti_@identifier_#write")
    void pathVariableEndpoint_unprovisionedPartner_isRefused() throws Exception {
        mockMvc
            .perform(MockMvcRequestBuilders.post(IDENTIFIER_ENTRIES.formatted(PARTNER_S)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath(ERROR_CODE).value(NOT_PROVISIONED));
        assertThat(repos.identifierEntry.findAll()).isEmpty();
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = PARTNER_S + "=ti_@businesspartner_#write")
    void updatePartner_unprovisionedPartner_isRefused() throws Exception {
        mockMvc
            .perform(
                json(
                    MockMvcRequestBuilders.put("/api/v2/internal/management/business-partners/" + PARTNER_S),
                    """
                    { "name": "New Name" }
                    """
                )
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath(ERROR_CODE).value(NOT_PROVISIONED));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = PARTNER_S + "=ti_@protectedverificationsubmission_#write")
    void requestBodyEndpoint_unprovisionedPartner_isRefused() throws Exception {
        mockMvc
            .perform(
                json(
                    MockMvcRequestBuilders.post("/api/v1/internal/trust/protected-verification-submissions"),
                    """
                    {
                      "partnerId": "%s",
                      "sbnId": "%s",
                      "entityName": "Hello World AG",
                      "category": "PERSONAL_ADMINISTRATIVE_NUMBER",
                      "reason": "needed for the process"
                    }
                    """.formatted(PARTNER_S, UUID.randomUUID())
                )
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath(ERROR_CODE).value(NOT_PROVISIONED));
        assertThat(repos.protectedVerificationSubmission.findAll()).isEmpty();
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = PARTNER_S + "=ti_@order_#write")
    void placeOrder_baseRegistration_isAllowed_otherProductsAreRefused() throws Exception {
        var orders = "/api/v2/internal/order/business-partners/" + PARTNER_S + "/orders";

        mockMvc
            .perform(
                json(
                    MockMvcRequestBuilders.post(orders),
                    """
                    { "productType": "ADDITIONAL_DID" }
                    """
                )
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath(ERROR_CODE).value(NOT_PROVISIONED));

        mockMvc
            .perform(
                json(
                    MockMvcRequestBuilders.post(orders),
                    """
                    { "productType": "BASE_REGISTRATION" }
                    """
                )
            )
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.productType").value("BASE_REGISTRATION"));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = PARTNER_S + "=ti_@businesspartner_#read")
    void readEndpoint_unprovisionedPartner_isAllowed() throws Exception {
        mockMvc
            .perform(MockMvcRequestBuilders.get("/api/v2/internal/management/business-partners/" + PARTNER_S))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.provisioned").value(false));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = PARTNER_S + "=ti_@identifier_#read")
    void missingRole_isForbiddenWithoutRevealingTheProvisioning() throws Exception {
        mockMvc
            .perform(MockMvcRequestBuilders.post(IDENTIFIER_ENTRIES.formatted(PARTNER_S)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath(ERROR_CODE).value("resource_forbidden"));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = UNKNOWN_S + "=ti_@status_#write")
    void unknownPartner_isNotProvisioned() throws Exception {
        // Unknown partners must not pass the active-partner guard.
        mockMvc
            .perform(
                MockMvcRequestBuilders.post("/api/v1/status/business-entities/" + UNKNOWN_S + "/status-list-entries/")
                    .contentType("application/statuslist+jwt")
                    .content("ignored")
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath(ERROR_CODE).value(NOT_PROVISIONED));
    }

    @Test
    @WithJeapAuthenticationToken
    void createPartnerV3_isNotProvisionedAndHasNoDidSlot() throws Exception {
        mockMvc
            .perform(
                json(
                    MockMvcRequestBuilders.post("/api/v3/internal/management/business-partners/"),
                    """
                    {
                      "name": "New Partner AG",
                      "partnerType": "BUSINESS",
                      "address": { "street": "Some Street", "city": "Zurich", "postalCode": "8000", "country": "Switzerland" },
                      "contact": {
                        "firstName": "John", "lastName": "Doe", "email": "john@example.com",
                        "phone": "+41791122334", "correspondingLanguage": "DE"
                      }
                    }
                    """
                )
            )
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.provisioned").value(false))
            .andExpect(jsonPath("$.payedForDIDSlots").value(0));
        assertThat(repos.identifierEntry.findAll()).isEmpty();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
