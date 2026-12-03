package ch.admin.bj.swiyu.core.business.common.saferpay.client;

import static java.util.Objects.requireNonNull;

import ch.admin.bj.swiyu.core.business.common.exceptions.ExternalSystem;
import ch.admin.bj.swiyu.core.business.common.exceptions.ExternalSystemException;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCancelCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCancelResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCaptureCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCaptureResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayInitializePaymentCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayInitializeResult;
import ch.admin.bj.swiyu.saferpay.client.api.PaymentPageApi;
import ch.admin.bj.swiyu.saferpay.client.api.TransactionApi;
import ch.admin.bj.swiyu.saferpay.client.invoker.ApiClient;
import ch.admin.bj.swiyu.saferpay.client.model.*;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * {@link SaferpayClient} implementation on top of the OpenAPI-generated client in
 * {@code ch.admin.bj.swiyu.saferpay.client}.
 *
 * <p>The generated {@link ApiClient} has to be configured with the Saferpay base url and, if
 * required, the HTTP basic credentials of the Saferpay API user:
 *
 * <pre>{@code
 * var apiClient = new ApiClient(restClient).setBasePath(baseUrl);
 * apiClient.setUsername(apiUser);
 * apiClient.setPassword(apiPassword);
 * var saferpayClient = new DefaultSaferpayClient(apiClient, paymentProperties.saferpay());
 * }</pre>
 */
public class DefaultSaferpayClient implements SaferpayClient {

    /** Version of the Saferpay JSON API sent in the {@code SpecVersion} request header. */
    private static final String SPEC_VERSION = "1.55";

    /** Saferpay expects 0 for the first attempt and an increasing value for retries. */
    private static final int FIRST_ATTEMPT = 0;

    /** Saferpay operations, named as in the Saferpay JSON API and used in the error messages. */
    private static final String INITIALIZE = "PaymentPage/Initialize";
    private static final String ASSERT = "PaymentPage/Assert";
    private static final String CAPTURE = "Transaction/Capture";
    private static final String CANCEL = "Transaction/Cancel";

    private final PaymentPageApi paymentPageApi;
    private final TransactionApi transactionApi;
    private final SaferpayClientProperties properties;

    /**
     * @param apiClient generated client, configured with base url and credentials
     * @param properties Saferpay terminal and customer ids plus the optional Payment Page configuration
     */
    public DefaultSaferpayClient(ApiClient apiClient, SaferpayClientProperties properties) {
        this.paymentPageApi = new PaymentPageApi(requireNonNull(apiClient));
        this.transactionApi = new TransactionApi(requireNonNull(apiClient));
        this.properties = requireNonNull(properties);
    }

    @Override
    public SaferpayInitializeResult initialize(SaferpayInitializePaymentCommand command) {
        var request = toInitializePaymentPageRequest(command);
        var response = callSaferpay(INITIALIZE, () -> paymentPageApi.paymentPageInitialize(request));
        return new SaferpayInitializeResult(
            response.getToken(),
            response.getRedirectUrl(),
            response.getExpiration().toInstant()
        );
    }

    @Override
    public SaferpayAssertResult assertPayment(SaferpayAssertCommand command) {
        var request = toInfoRequest(command);
        var response = callSaferpay(ASSERT, () -> paymentPageApi.paymentPageAssert(request));
        return toSaferpayAssertResult(response);
    }

    /**
     * The Capture response of API version 1.55 only carries the capture id, the status and the date,
     * not the full transaction of the deprecated 1.44 response. The returned transaction is therefore
     * reconstructed from the response and the transaction reference of the command.
     */
    @Override
    public SaferpayCaptureResult captureTransaction(SaferpayCaptureCommand command) {
        var request = toCaptureRequest(command);
        var response = callSaferpay(CAPTURE, () -> transactionApi.transactionCapture(request));
        return toSaferpayCaptureResult(command, response);
    }

    /**
     * Like {@link #captureTransaction(SaferpayCaptureCommand)}: the Cancel response of API version
     * 1.55 no longer contains the transaction container, so it is reconstructed from the response.
     */
    @Override
    public SaferpayCancelResult cancelTransaction(SaferpayCancelCommand command) {
        var request = toCancelRequest(command);
        var response = callSaferpay(CANCEL, () -> transactionApi.transactionCancel(request));
        return new SaferpayCancelResult(command.transactionId(), response.getDate().toInstant(), response.getOrderId());
    }

    /**
     * Calls Saferpay and translates any failure into a {@link ExternalSystemException}, so the
     * callers only deal with the domain result: a Saferpay error status keeps its status code, a
     * response without body becomes a {@code 502} and an unreachable Saferpay a {@code 503}.
     *
     * @param operation Saferpay operation, used in the error message (e.g. {@code PaymentPage/Assert})
     * @param call the generated client call
     * @param <T> response type of the operation
     * @return the response body, never {@code null}
     */
    private static <T> T callSaferpay(String operation, Supplier<T> call) {
        try {
            return requireResponse(operation, call.get());
        } catch (RestClientResponseException e) {
            throw new ExternalSystemException(
                "Error with system 'SAFERPAY' during %s.".formatted(operation),
                ExternalSystem.SAFERPAY,
                e.getStatusCode(),
                e
            );
        } catch (ResourceAccessException e) {
            // no response at all: connection refused, timeout, TLS handshake failed, ...
            throw new ExternalSystemException(
                "Error with system 'SAFERPAY' during %s: Saferpay could not be reached.".formatted(operation),
                ExternalSystem.SAFERPAY,
                HttpStatus.SERVICE_UNAVAILABLE,
                e
            );
        }
    }

    /** Guards against Saferpay answering with an empty body, which would otherwise fail as an NPE. */
    private static <T> T requireResponse(String operation, T response) {
        if (response == null) {
            throw new ExternalSystemException(
                "Error with system 'SAFERPAY' during %s: received an empty response body.".formatted(operation),
                ExternalSystem.SAFERPAY,
                HttpStatus.BAD_GATEWAY
            );
        }
        return response;
    }

    private static SaferpayCaptureResult toSaferpayCaptureResult(
        SaferpayCaptureCommand command,
        CaptureResponse response
    ) {
        return new SaferpayCaptureResult(command.transactionId(), response.getStatus(), response.getDate().toInstant());
    }

    private CaptureRequest toCaptureRequest(SaferpayCaptureCommand source) {
        return new CaptureRequest()
            .requestHeader(requestHeader())
            .transactionReference(new TransactionReference().transactionId(source.transactionId()));
    }

    private static SaferpayAssertResult toSaferpayAssertResult(PaymentPageTransactionInfoResponse response) {
        return new SaferpayAssertResult(
            toSaferpayTransaction(response.getTransaction(), response.getPaymentMeans()),
            toLiability(response.getLiability())
        );
    }

    private CancelRequest toCancelRequest(SaferpayCancelCommand source) {
        return new CancelRequest()
            .requestHeader(requestHeader())
            .transactionReference(new TransactionReference().transactionId(source.transactionId()));
    }

    private InitializePaymentPageRequest toInitializePaymentPageRequest(SaferpayInitializePaymentCommand command) {
        var request = new InitializePaymentPageRequest()
            .requestHeader(requestHeader())
            .terminalId(properties.terminalId())
            .payment(
                new PaymentPagePayment()
                    .amount(
                        new AmountWithoutZero()
                            .value(Long.toString(command.amountValue()))
                            .currencyCode(command.currency())
                    )
                    .orderId(command.orderId())
                    .description(command.description())
            )
            .returnUrl(new ReturnUrl().url(command.returnUrl()))
            .notification(toNotification(command));
        if (properties.configSet() != null && !properties.configSet().isBlank()) {
            request.configSet(properties.configSet());
        }
        return request;
    }

    private Notification toNotification(SaferpayInitializePaymentCommand command) {
        var notifyUrl = notifyUrlFor(command);
        return new Notification().successNotifyUrl(notifyUrl).failNotifyUrl(notifyUrl);
    }

    /**
     * Saferpay calls the notify url with a plain GET and sends no data, so the payment has to be
     * identified by the url itself: the query parameter matches the {@code referenceId} expected by
     * {@code SaferpayNotifyB2BController}.
     */
    private String notifyUrlFor(SaferpayInitializePaymentCommand command) {
        var notifyUrl = properties.notifyUrl();
        return UriComponentsBuilder.fromUri(notifyUrl)
            .queryParam("referenceId", command.orderId())
            .build()
            .toUriString();
    }

    private InfoRequest toInfoRequest(SaferpayAssertCommand command) {
        return new InfoRequest().requestHeader(requestHeader()).token(command.token());
    }

    private RequestHeader requestHeader() {
        return new RequestHeader()
            .specVersion(SPEC_VERSION)
            .customerId(properties.customerId())
            .requestId(UUID.randomUUID().toString())
            .retryIndicator(FIRST_ATTEMPT);
    }

    private static SaferpayAssertResult.SaferpayTransaction toSaferpayTransaction(
        PaymentTransaction transaction,
        PaymentMeansInfo paymentMeans
    ) {
        return new SaferpayAssertResult.SaferpayTransaction(
            transaction.getId(),
            transaction.getStatus(),
            transaction.getType(),
            toAmount(transaction.getAmount()),
            transaction.getAmount().getCurrencyCode(),
            transaction.getDate().toInstant(),
            transaction.getOrderId(),
            transaction.getAcquirerName(),
            toPaymentMeans(paymentMeans)
        );
    }

    private static SaferpayAssertResult.SaferpayAmount toAmount(AmountWithoutZero amount) {
        return new SaferpayAssertResult.SaferpayAmount(Long.parseLong(amount.getValue()), amount.getCurrencyCode());
    }

    @SuppressWarnings({ "java:S2589", "ConstantConditions" }) // we do not trust saferpay openapi not null
    private static SaferpayAssertResult.SaferpayPaymentMeans toPaymentMeans(PaymentMeansInfo paymentMeans) {
        if (
            paymentMeans == null ||
            paymentMeans.getBrand() == null ||
            paymentMeans.getBrand().getPaymentMethod() == null
        ) {
            return null;
        }
        return new SaferpayAssertResult.SaferpayPaymentMeans(
            new SaferpayAssertResult.SaferpayBrand(paymentMeans.getBrand().getPaymentMethod()),
            cardHolderName(paymentMeans.getCard())
        );
    }

    /** Saferpay only returns a holder name for card payments, and even then only if it is known. */
    private static String cardHolderName(CardInfo card) {
        if (card == null || card.getHolderName() == null || card.getHolderName().isBlank()) {
            return null;
        }
        return card.getHolderName();
    }

    private static SaferpayAssertResult.SaferpayLiability toLiability(LiabilityInfo liability) {
        if (liability == null) {
            return null;
        }
        return new SaferpayAssertResult.SaferpayLiability(Boolean.TRUE.equals(liability.getLiabilityShift()));
    }
}
