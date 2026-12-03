package ch.admin.bj.swiyu.core.business.common.saferpay.client;

import static ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayAmount;
import static ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayBrand;
import static ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayLiability;
import static ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayPaymentMeans;
import static ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayTransaction;

import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.*;
import java.time.Duration;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;

/**
 * Stand-in for Saferpay, active with {@code saferpay.mock=true}. Even the Saferpay TEST environment is
 * only reachable with the mTLS client certificate and from a whitelisted source IP, which a developer
 * machine and the build pipeline do not have. The mock allows to start the application and to use the
 * payment endpoint there anyway. Stages with certificate and network access run with the mock disabled.
 */
@Slf4j
public class MockSaferpayClient implements SaferpayClient {

    private static final String TRANSACTION_TYPE = "Payment";
    private static final String MOCK_ACQUIRER = "Mock Acquirer";
    private static final String CURRENCY = "CHF";

    public MockSaferpayClient() {
        log.info("Running with mocked saferpay client");
    }

    @Override
    public SaferpayInitializeResult initialize(SaferpayInitializePaymentCommand command) {
        log.debug("Mocking invocation of Saferpay PaymentPage/Initialize for orderId {}", command.orderId());
        return new SaferpayInitializeResult(
            "mock-token-" + command.orderId(),
            "https://mock.saferpay.local/redirect/" + command.orderId(),
            Instant.now().plus(Duration.ofMinutes(30))
        );
    }

    @Override
    public SaferpayAssertResult assertPayment(SaferpayAssertCommand command) {
        log.debug("Mocking invocation of Saferpay PaymentPage/Assert for token {}", command.token());
        var transaction = new SaferpayTransaction(
            "mock-txn-" + command.token(),
            "AUTHORIZED",
            TRANSACTION_TYPE,
            new SaferpayAmount(50_000, CURRENCY),
            CURRENCY,
            Instant.now(),
            command.token(),
            MOCK_ACQUIRER,
            new SaferpayPaymentMeans(new SaferpayBrand("VISA"), "Max Mustermann")
        );
        var liability = new SaferpayLiability(true);
        return new SaferpayAssertResult(transaction, liability);
    }

    @Override
    public SaferpayCaptureResult captureTransaction(SaferpayCaptureCommand command) {
        log.debug(
            "Mocking invocation of Saferpay Transaction/Capture for transactionReference {}",
            command.transactionId()
        );
        return new SaferpayCaptureResult(command.transactionId(), "CAPTURED", Instant.now());
    }

    @Override
    public SaferpayCancelResult cancelTransaction(SaferpayCancelCommand command) {
        log.debug(
            "Mocking invocation of Saferpay Transaction/Cancel for transactionReference {}",
            command.transactionId()
        );
        return new SaferpayCancelResult(command.transactionId(), Instant.now(), "mock-order");
    }
}
