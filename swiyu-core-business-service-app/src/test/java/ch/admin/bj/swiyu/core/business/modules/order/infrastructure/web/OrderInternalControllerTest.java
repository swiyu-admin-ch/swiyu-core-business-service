package ch.admin.bj.swiyu.core.business.modules.order.infrastructure.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.admin.bj.swiyu.core.business.common.infrastructure.web.controller.RestExceptionHandler;
import ch.admin.bj.swiyu.core.business.common.security.RequireActiveBusinessPartnerValidator;
import ch.admin.bj.swiyu.core.business.modules.order.service.OrderService;
import java.sql.SQLException;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
class OrderInternalControllerTest {

    @Mock
    OrderService orderService;

    @Mock
    RequireActiveBusinessPartnerValidator validator;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new OrderInternalController(orderService, validator))
            .setControllerAdvice(new RestExceptionHandler())
            .build();
    }

    @ParameterizedTest
    @ValueSource(strings = { "order_bp_product_open_key", "order_submission_not_expired_key" })
    void duplicateOrder_returnsProductNotAvailable(String constraint) throws Exception {
        when(orderService.placeOrder(any(), any())).thenThrow(integrityViolation(constraint));
        placeOrder().andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("product_not_available"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
        strings = {
            "order_business_partner_id_fk",
            "prefix_order_bp_product_open_key",
            "order_submission_not_expired_key_suffix",
        }
    )
    void unrelatedOrMissingConstraint_keepsGenericIntegrityError(String constraint) throws Exception {
        when(orderService.placeOrder(any(), any())).thenThrow(integrityViolation(constraint));
        placeOrder().andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("data_invalid"));
    }

    @Test
    void constraintNameOnlyInMessage_keepsGenericIntegrityError() throws Exception {
        when(orderService.placeOrder(any(), any())).thenThrow(
            new DataIntegrityViolationException(
                "order_bp_product_open_key",
                new RuntimeException("order_submission_not_expired_key")
            )
        );
        placeOrder().andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("data_invalid"));
    }

    private static DataIntegrityViolationException integrityViolation(String constraint) {
        return new DataIntegrityViolationException(
            "Insert failed",
            new ConstraintViolationException("Constraint violation", new SQLException("Database error"), constraint)
        );
    }

    private org.springframework.test.web.servlet.ResultActions placeOrder() throws Exception {
        return mockMvc.perform(
            MockMvcRequestBuilders.post("/api/v2/internal/order/business-partners/" + UUID.randomUUID() + "/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productType\":\"BASE_REGISTRATION\"}")
        );
    }
}
