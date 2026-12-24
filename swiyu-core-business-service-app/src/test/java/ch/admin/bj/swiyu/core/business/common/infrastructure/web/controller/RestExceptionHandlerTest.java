package ch.admin.bj.swiyu.core.business.common.infrastructure.web.controller;

import static org.assertj.core.api.Assertions.assertThat;

import ch.admin.bj.swiyu.core.business.common.exceptions.ExternalSystem;
import ch.admin.bj.swiyu.core.business.common.exceptions.ExternalSystemException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

class RestExceptionHandlerTest {

    private final RestExceptionHandler handler = new RestExceptionHandler();

    @ParameterizedTest
    @CsvSource(
        {
            "UNAUTHORIZED, BAD_GATEWAY",
            "BAD_REQUEST, BAD_GATEWAY",
            "INTERNAL_SERVER_ERROR, BAD_GATEWAY",
            "SERVICE_UNAVAILABLE, SERVICE_UNAVAILABLE",
        }
    )
    void handleExternalSystemException_neverPassesTheUpstreamStatusOn(HttpStatus upstream, HttpStatus expected) {
        var exception = new ExternalSystemException("PaymentPage/Initialize", ExternalSystem.SAFERPAY, upstream);

        var response = handler.handleExternalSystemException(exception, new MockHttpServletRequest());

        assertThat(response.getStatusCode()).isEqualTo(expected);
        assertThat(response.getBody()).contains("SAFERPAY");
    }
}
