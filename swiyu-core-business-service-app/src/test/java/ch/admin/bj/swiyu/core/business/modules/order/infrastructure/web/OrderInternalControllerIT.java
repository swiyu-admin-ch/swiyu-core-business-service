package ch.admin.bj.swiyu.core.business.modules.order.infrastructure.web;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.ENTITY_A_S;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.ENTITY_B_S;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.ENTITY_C;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.ENTITY_C_S;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.insertTestBusinessPartners;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.SaferpayClient;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayInitializeResult;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionStatus;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.TrustOnboardingSubmissionTestData;
import ch.admin.bj.swiyu.core.business.test.WithExtendedJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.ObjectMapper;

/** Partner A is a governmental institution, so its orders are free; partner B is a business. */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@WithAllTestContainerInitializers
class OrderInternalControllerIT {

    private static final String READ_ROLE = "ti_@order_#read";
    private static final String WRITE_ROLE = "ti_@order_#write";
    private static final String PARTNER_A_URL = "/api/v2/internal/order/business-partners/" + ENTITY_A_S;
    private static final String DID_ORDER = "{\"productType\":\"ADDITIONAL_DID\"}";
    private static final String RETURN_URL_BODY = "{\"returnUrl\":\"https://portal.example.local/return\"}";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    TestRepositories repos;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    TransactionalOutbox transactionalOutbox;

    @MockitoBean
    SaferpayClient saferpayClient;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
        insertTestBusinessPartners(repos.businessPartner);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_B_S + "=" + WRITE_ROLE)
    void initiateOrderPayment_createdThenResumedByTheSameOrderWriteRole() throws Exception {
        var order = repos.order.saveAndFlush(
            new Order(UUID.randomUUID(), UUID.fromString(ENTITY_B_S), ProductType.ADDITIONAL_DID)
        );
        when(saferpayClient.initialize(any())).thenReturn(
            new SaferpayInitializeResult("token", "https://saferpay.example/checkout", Instant.now().plusSeconds(600))
        );
        var path = paymentPath(ENTITY_B_S, order.getId());
        var url = "{\"returnUrl\":\"https://portal.example.local/return\"}";

        var first = mockMvc
            .perform(post(path, url))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.orderId").value(order.getId().toString()))
            .andExpect(jsonPath("$.redirectUrl").value("https://saferpay.example/checkout"))
            .andReturn();
        var id = objectMapper.readTree(first.getResponse().getContentAsString()).path("id").asString();

        mockMvc.perform(post(path, url)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_A_S + "=" + WRITE_ROLE)
    void initiateOrderPayment_orderOfAnotherPartnerIsNotFound() throws Exception {
        var order = repos.order.saveAndFlush(
            new Order(UUID.randomUUID(), UUID.fromString(ENTITY_B_S), ProductType.ADDITIONAL_DID)
        );
        mockMvc
            .perform(
                post(paymentPath(ENTITY_A_S, order.getId()), "{\"returnUrl\":\"https://portal.example.local/return\"}")
            )
            .andExpect(status().isNotFound());
        verifyNoInteractions(saferpayClient);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_A_S + "=" + READ_ROLE)
    void initiateOrderPayment_readRoleCannotInitiatePayment() throws Exception {
        mockMvc
            .perform(
                post(
                    paymentPath(ENTITY_A_S, UUID.randomUUID()),
                    "{\"returnUrl\":\"https://portal.example.local/return\"}"
                )
            )
            .andExpect(status().isForbidden());
        verifyNoInteractions(saferpayClient);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_B_S + "=" + WRITE_ROLE)
    void initiateOrderPayment_rejectsSettledOrder() throws Exception {
        var order = new Order(UUID.randomUUID(), UUID.fromString(ENTITY_B_S), ProductType.ADDITIONAL_DID);
        order.settlePaid();
        repos.order.saveAndFlush(order);
        mockMvc
            .perform(
                post(paymentPath(ENTITY_B_S, order.getId()), "{\"returnUrl\":\"https://portal.example.local/return\"}")
            )
            .andExpect(status().isConflict());
        verifyNoInteractions(saferpayClient);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_B_S + "=" + WRITE_ROLE)
    void initiateOrderPayment_rejectsReturnUrlOutsideAllowedOrigins() throws Exception {
        var order = repos.order.saveAndFlush(
            new Order(UUID.randomUUID(), UUID.fromString(ENTITY_B_S), ProductType.ADDITIONAL_DID)
        );
        mockMvc
            .perform(post(paymentPath(ENTITY_B_S, order.getId()), "{\"returnUrl\":\"https://other.example/return\"}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(saferpayClient);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_B_S + "=" + WRITE_ROLE)
    void initiateOrderPayment_rejectsTimedOutTrustSubmission() throws Exception {
        var partnerId = UUID.fromString(ENTITY_B_S);
        var submission = repos.trustOnboardingSubmission.saveAndFlush(
            TrustOnboardingSubmissionTestData.trustOnboardingSubmission(
                UUID.randomUUID(),
                partnerId,
                TrustOnboardingSubmissionStatus.UNSUBMITTED_TIMEOUT
            )
        );
        var order = repos.order.saveAndFlush(
            new Order(UUID.randomUUID(), partnerId, ProductType.TRUST_REGISTRATION, submission.getId())
        );
        mockMvc
            .perform(
                post(paymentPath(ENTITY_B_S, order.getId()), "{\"returnUrl\":\"https://portal.example.local/return\"}")
            )
            .andExpect(status().isBadRequest());
        verifyNoInteractions(saferpayClient);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_C_S + "=" + WRITE_ROLE)
    void initiateOrderPayment_unprovisionedPartner_canPayTheBaseRegistration() throws Exception {
        markPartnerCAsUnprovisioned();
        var order = repos.order.saveAndFlush(new Order(UUID.randomUUID(), ENTITY_C, ProductType.BASE_REGISTRATION));
        when(saferpayClient.initialize(any())).thenReturn(
            new SaferpayInitializeResult("token", "https://saferpay.example/checkout", Instant.now().plusSeconds(600))
        );

        mockMvc.perform(post(paymentPath(ENTITY_C_S, order.getId()), RETURN_URL_BODY)).andExpect(status().isCreated());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_C_S + "=" + WRITE_ROLE)
    void initiateOrderPayment_unprovisionedPartner_cannotPayAnAdditionalDid() throws Exception {
        markPartnerCAsUnprovisioned();
        var order = repos.order.saveAndFlush(new Order(UUID.randomUUID(), ENTITY_C, ProductType.ADDITIONAL_DID));

        mockMvc
            .perform(post(paymentPath(ENTITY_C_S, order.getId()), RETURN_URL_BODY))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.errorCode").value("partner_not_provisioned"));
        verifyNoInteractions(saferpayClient);
    }

    private void markPartnerCAsUnprovisioned() {
        jdbcTemplate.update("UPDATE business_entity SET provisioned = FALSE WHERE id = ?", ENTITY_C);
    }

    private static String paymentPath(String partnerId, UUID orderId) {
        return "/api/v2/internal/order/business-partners/%s/orders/%s/payments".formatted(partnerId, orderId);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_A_S + "=" + READ_ROLE)
    void getProductOffer_ownPartner_returnsAvailabilityAndPayment() throws Exception {
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(PARTNER_A_URL + "/product-offer").param("productType", "ADDITIONAL_DID")
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.productType").value("ADDITIONAL_DID"))
            .andExpect(jsonPath("$.availability.available").value(true))
            .andExpect(jsonPath("$.payment.required").value(false))
            .andExpect(jsonPath("$.payment.notRequiredReason").value("GOVERNMENTAL"));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_B_S + "=" + READ_ROLE)
    void getProductOffer_roleForAnotherPartner_isForbidden() throws Exception {
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(PARTNER_A_URL + "/product-offer").param("productType", "ADDITIONAL_DID")
            )
            .andExpect(status().isForbidden());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_A_S + "=" + WRITE_ROLE)
    void placeOrder_freeOrder_isCreatedSettled_andASecondOneIsRefused() throws Exception {
        mockMvc
            .perform(post(PARTNER_A_URL + "/orders", DID_ORDER))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.productType").value("ADDITIONAL_DID"))
            .andExpect(jsonPath("$.status").value("SETTLED"))
            .andExpect(jsonPath("$.paymentNotRequiredReason").value("GOVERNMENTAL"));

        // settled but not provisioned yet: still in progress
        mockMvc
            .perform(post(PARTNER_A_URL + "/orders", DID_ORDER))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorCode").value("product_not_available"));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_A_S + "=" + READ_ROLE)
    void placeOrder_withReadRoleOnly_isForbidden() throws Exception {
        mockMvc.perform(post(PARTNER_A_URL + "/orders", DID_ORDER)).andExpect(status().isForbidden());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_A_S + "=" + WRITE_ROLE)
    void placeOrder_trustWithoutSubmission_isBadRequest() throws Exception {
        mockMvc
            .perform(post(PARTNER_A_URL + "/orders", "{\"productType\":\"TRUST_REGISTRATION\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(bpRoles = ENTITY_A_S + "=" + WRITE_ROLE + "," + READ_ROLE)
    void getOrderAndSearchOrders_returnThePlacedOrder() throws Exception {
        var response = mockMvc
            .perform(post(PARTNER_A_URL + "/orders", DID_ORDER))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
        var orderId = objectMapper.readTree(response).get("id").asString();

        mockMvc
            .perform(MockMvcRequestBuilders.get(PARTNER_A_URL + "/orders/" + orderId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(orderId));
        mockMvc
            .perform(MockMvcRequestBuilders.get(PARTNER_A_URL + "/orders").param("productTypes", "ADDITIONAL_DID"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].id").value(orderId))
            .andExpect(jsonPath("$.page.totalElements").value(1));
        mockMvc
            .perform(MockMvcRequestBuilders.get(PARTNER_A_URL + "/orders/" + UUID.randomUUID()))
            .andExpect(status().isNotFound());
    }

    private static MockHttpServletRequestBuilder post(String url, String body) {
        return MockMvcRequestBuilders.post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
