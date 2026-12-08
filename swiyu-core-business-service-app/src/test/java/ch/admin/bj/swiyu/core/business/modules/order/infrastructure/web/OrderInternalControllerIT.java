package ch.admin.bj.swiyu.core.business.modules.order.infrastructure.web;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.ENTITY_A_S;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.ENTITY_B_S;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.insertTestBusinessPartners;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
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

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    TestRepositories repos;

    @MockitoBean
    TransactionalOutbox transactionalOutbox;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
        insertTestBusinessPartners(repos.businessPartner);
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
