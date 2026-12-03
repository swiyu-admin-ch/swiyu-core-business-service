package ch.admin.bj.swiyu.core.business.common.saferpay.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.admin.bj.swiyu.core.business.common.exceptions.ExternalSystem;
import ch.admin.bj.swiyu.core.business.common.exceptions.ExternalSystemException;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCaptureCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayInitializePaymentCommand;
import ch.admin.bj.swiyu.saferpay.client.invoker.ApiClient;
import java.net.URI;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies how {@link DefaultSaferpayClient} maps Saferpay responses and translates failures into
 * {@link ExternalSystemException}s, using the real generated client against a mock HTTP server.
 */
class DefaultSaferpayClientTest {

    private static final String BASE_URL = "https://test.saferpay.com/Api";
    private static final String NOTIFY_URL = "https://cbs.example/api/v1/saferpay/notify";
    private static final String INITIALIZE_URL = BASE_URL + "/Payment/v1/PaymentPage/Initialize";
    private static final String ASSERT_URL = BASE_URL + "/Payment/v1/PaymentPage/Assert";
    private static final String CAPTURE_URL = BASE_URL + "/Payment/v1/Transaction/Capture";
    private static final SaferpayInitializePaymentCommand COMMAND = new SaferpayInitializePaymentCommand(
        "P-AAAAAAAA",
        15_000,
        "CHF",
        "Registration",
        "https://return"
    );

    private MockRestServiceServer server;
    private DefaultSaferpayClient client;

    @BeforeEach
    void setUp() {
        client = clientWithConfigSet(null);
    }

    /**
     * Production serializes the request DTOs with the Spring Boot 4 RestClient, i.e. Jackson 3. Mirroring
     * that here matters: with the plain RestClient defaults the {@code JsonNullable} regression (nullable
     * fields sent as {@code {"present":false,...}}) would not show up.
     */
    private DefaultSaferpayClient clientWithConfigSet(String configSet) {
        return client(URI.create(NOTIFY_URL), configSet);
    }

    private DefaultSaferpayClient client(URI notifyUrl, String configSet) {
        var restClientBuilder = RestClient.builder().configureMessageConverters(converters ->
            converters
                .registerDefaults()
                .withJsonConverter(new JacksonJsonHttpMessageConverter(JsonMapper.builder().build()))
        );
        server = MockRestServiceServer.bindTo(restClientBuilder).build();
        var apiClient = new ApiClient(restClientBuilder.build()).setBasePath(BASE_URL);
        return new DefaultSaferpayClient(
            apiClient,
            new SaferpayClientProperties("terminal-1", "customer-1", URI.create(BASE_URL), notifyUrl, configSet, null)
        );
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @Test
    void initialize_validResponse_returnsResult() {
        server
            .expect(requestTo(INITIALIZE_URL))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.RequestHeader.SpecVersion").value("1.55"))
            .andExpect(jsonPath("$.TerminalId").value("terminal-1"))
            // unset nullable properties have to be omitted, not sent as JsonNullable objects
            .andExpect(jsonPath("$.ConfigSet").doesNotExist())
            .andExpect(jsonPath("$.Payment.OrderId").value("P-AAAAAAAA"))
            // Saferpay sends no data with the callback, so the payment has to be identified by the url
            .andExpect(jsonPath("$.Notification.SuccessNotifyUrl").value(NOTIFY_URL + "?referenceId=P-AAAAAAAA"))
            .andRespond(
                withSuccess(
                    """
                    {"Token":"token-1","RedirectUrl":"https://saferpay.example/redirect",
                     "Expiration":"2026-01-01T00:00:00Z"}
                    """,
                    MediaType.APPLICATION_JSON
                )
            );

        var result = client.initialize(COMMAND);

        assertThat(result.token()).isEqualTo("token-1");
        assertThat(result.redirectUrl()).isEqualTo("https://saferpay.example/redirect");
        assertThat(result.expiration()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
    }

    @Test
    void initialize_notifyUrlMissing_throwsInsteadOfSilentlySkippingTheNotification() {
        var clientWithoutNotifyUrl = client(null, null);

        assertThatThrownBy(() -> clientWithoutNotifyUrl.initialize(COMMAND)).isInstanceOf(
            IllegalArgumentException.class
        );
    }

    @Test
    void initialize_configSetConfigured_sendsPlainString() {
        var clientWithConfigSet = clientWithConfigSet("cbs-payment-test");
        server
            .expect(requestTo(INITIALIZE_URL))
            .andExpect(jsonPath("$.ConfigSet").value("cbs-payment-test"))
            .andRespond(
                withSuccess(
                    """
                    {"Token":"token-1","RedirectUrl":"https://saferpay.example/redirect",
                     "Expiration":"2026-01-01T00:00:00Z"}
                    """,
                    MediaType.APPLICATION_JSON
                )
            );

        assertThat(clientWithConfigSet.initialize(COMMAND).token()).isEqualTo("token-1");
    }

    @Test
    void initialize_emptyResponseBody_throwsBadGateway() {
        server.expect(requestTo(INITIALIZE_URL)).andRespond(withStatus(HttpStatus.OK));

        var thrown = catchThrowable(() -> client.initialize(COMMAND));

        assertThat(thrown)
            .isInstanceOf(ExternalSystemException.class)
            .hasMessageContaining("PaymentPage/Initialize")
            .hasMessageContaining("received an empty response body");
        assertThat(((ExternalSystemException) thrown).getExternalSystem()).isEqualTo(ExternalSystem.SAFERPAY);
        assertThat(((ExternalSystemException) thrown).getHttpStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void initialize_saferpayErrorStatus_keepsSaferpayStatusCode() {
        server
            .expect(requestTo(INITIALIZE_URL))
            .andRespond(
                withStatus(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(
                        """
                        {"Behavior":"ABORT","ErrorName":"INVALID_PARAMETER","ErrorMessage":"bad request"}
                        """
                    )
            );

        assertThatThrownBy(() -> client.initialize(COMMAND))
            .isInstanceOf(ExternalSystemException.class)
            .hasMessageContaining("PaymentPage/Initialize")
            .hasCauseInstanceOf(RestClientResponseException.class)
            .extracting(e -> ((ExternalSystemException) e).getHttpStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void initialize_saferpayNotReachable_throwsServiceUnavailable() {
        server
            .expect(requestTo(INITIALIZE_URL))
            .andRespond(request -> {
                throw new ResourceAccessException("Connection refused");
            });

        assertThatThrownBy(() -> client.initialize(COMMAND))
            .isInstanceOf(ExternalSystemException.class)
            .hasMessageContaining("PaymentPage/Initialize")
            .hasMessageContaining("Saferpay could not be reached")
            .hasCauseInstanceOf(ResourceAccessException.class)
            .extracting(e -> ((ExternalSystemException) e).getHttpStatusCode())
            .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void captureTransaction_documentedPayload_mapsStatus() {
        server
            .expect(requestTo(CAPTURE_URL))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.TransactionReference.TransactionId").value("txn-1"))
            .andRespond(
                withSuccess(
                    """
                    {
                      "ResponseHeader": {"SpecVersion": "1.55", "RequestId": "request-2"},
                      "CaptureId": "capture-1",
                      "Status": "CAPTURED",
                      "Date": "2026-01-01T00:00:00+01:00"
                    }
                    """,
                    MediaType.APPLICATION_JSON
                )
            );

        var result = client.captureTransaction(new SaferpayCaptureCommand("txn-1"));

        assertThat(result.status()).isEqualTo("CAPTURED");
    }

    @Test
    void assertPayment_documentedPayload_mapsTransactionAndPaymentMeans() {
        server
            .expect(requestTo(ASSERT_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(
                withSuccess(
                    """
                    {
                      "ResponseHeader": {"SpecVersion": "1.55", "RequestId": "request-1"},
                      "Transaction": {
                        "Type": "PAYMENT",
                        "Status": "AUTHORIZED",
                        "Id": "723n4MAjMdhjSAhAKEUdA8jtl9jb",
                        "Date": "2026-01-01T00:00:00+01:00",
                        "Amount": {"Value": "15000", "CurrencyCode": "CHF"},
                        "OrderId": "P-12345678",
                        "AcquirerName": "Saferpay Test Card"
                      },
                      "PaymentMeans": {
                        "Brand": {"PaymentMethod": "VISA", "Name": "VISA"},
                        "DisplayText": "xxxx xxxx xxxx 1234"
                      },
                      "Liability": {"LiabilityShift": true}
                    }
                    """,
                    MediaType.APPLICATION_JSON
                )
            );

        var result = client.assertPayment(new SaferpayAssertCommand("token-1"));

        assertThat(result.transaction().transactionId()).isEqualTo("723n4MAjMdhjSAhAKEUdA8jtl9jb");
        assertThat(result.transaction().currencyCode()).isEqualTo("CHF");
        assertThat(result.transaction().paymentMeans().brand().paymentMethod()).isEqualTo("VISA");
        assertThat(result.liability().liabilityShift()).isTrue();
    }

    @Test
    void assertPayment_capturedStatus_isMappedAsCaptured() {
        server
            .expect(requestTo(ASSERT_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(
                withSuccess(
                    """
                    {
                      "ResponseHeader": {"SpecVersion": "1.55", "RequestId": "request-3"},
                      "Transaction": {
                        "Type": "PAYMENT",
                        "Status": "CAPTURED",
                        "Id": "tx-captured",
                        "Date": "2026-01-01T00:00:00+01:00",
                        "Amount": {"Value": "15000", "CurrencyCode": "CHF"},
                        "OrderId": "P-12345678",
                        "AcquirerName": "Saferpay Test Card"
                      },
                      "PaymentMeans": {
                        "Brand": {"PaymentMethod": "VISA", "Name": "VISA"},
                        "DisplayText": "xxxx xxxx xxxx 1234"
                      },
                      "Liability": {"LiabilityShift": true}
                    }
                    """,
                    MediaType.APPLICATION_JSON
                )
            );

        var result = client.assertPayment(new SaferpayAssertCommand("token-1"));

        assertThat(result.transaction().status()).isEqualTo("CAPTURED");
    }

    @Test
    void assertPayment_cardPaymentMeans_mapsCardHolderName() {
        server
            .expect(requestTo(ASSERT_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(
                withSuccess(
                    """
                    {
                      "Transaction": {
                        "Type": "PAYMENT",
                        "Status": "AUTHORIZED",
                        "Id": "tx-1",
                        "Date": "2026-01-01T00:00:00+00:00",
                        "Amount": {"Value": "1500", "CurrencyCode": "CHF"},
                        "OrderId": "order-1"
                      },
                      "PaymentMeans": {
                        "Brand": {"PaymentMethod": "VISA", "Name": "VISA Saferpay Test"},
                        "DisplayText": "xxxx xxxx xxxx 1234",
                        "Card": {
                          "MaskedNumber": "912345xxxxxx1234",
                          "ExpYear": 2029,
                          "ExpMonth": 9,
                          "HolderName": "Max Mustermann"
                        }
                      }
                    }
                    """,
                    MediaType.APPLICATION_JSON
                )
            );

        var result = client.assertPayment(new SaferpayAssertCommand("token-1"));

        assertThat(result.transaction().paymentMeans().brand().paymentMethod()).isEqualTo("VISA");
        assertThat(result.transaction().paymentMeans().cardHolderName()).isEqualTo("Max Mustermann");
    }

    @Test
    void assertPayment_paymentMeansWithoutBrand_doesNotFailAndOmitsPaymentMeans() {
        server
            .expect(requestTo(ASSERT_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(
                withSuccess(
                    """
                    {
                      "Transaction": {
                        "Type": "PAYMENT",
                        "Status": "AUTHORIZED",
                        "Id": "tx-1",
                        "Date": "2026-01-01T00:00:00+00:00",
                        "Amount": {"Value": "1500", "CurrencyCode": "CHF"},
                        "OrderId": "order-1"
                      },
                      "PaymentMeans": {"DisplayText": "VISA"}
                    }
                    """,
                    MediaType.APPLICATION_JSON
                )
            );

        var result = client.assertPayment(new SaferpayAssertCommand("token-1"));

        assertThat(result.transaction().paymentMeans()).isNull();
    }
}
