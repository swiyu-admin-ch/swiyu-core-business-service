package ch.admin.bj.swiyu.core.business.modules.payment.service;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerA;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessExceptionErrorCode;
import ch.admin.bj.swiyu.core.business.common.exceptions.ExternalSystem;
import ch.admin.bj.swiyu.core.business.common.exceptions.ExternalSystemException;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.SaferpayClient;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayAmount;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayBrand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayLiability;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayPaymentMeans;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayTransaction;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCaptureResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayInitializeResult;
import ch.admin.bj.swiyu.core.business.modules.payment.api.OrderPaymentInitiation;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentInitializationRequestDto;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Amount;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Payment;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentStatus;
import ch.admin.bj.swiyu.core.business.modules.payment.exceptions.PaymentFinalizationFailedException;
import ch.admin.bj.swiyu.core.business.modules.payment.exceptions.PaymentInitializationFailedException;
import ch.admin.bj.swiyu.core.business.test.OrderTestData;
import ch.admin.bj.swiyu.core.business.test.PaymentTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.messagetype.ti.TiPaymentSucceededEvent;
import ch.admin.bj.swiyu.messagetype.ti.TiSendEmailCommand;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.HttpClientErrorException;

/**
 * Verifies the two-phase-transaction design: the PENDING payment is fully committed (visible to a
 * fresh repository read) before the Saferpay call happens, and the row is updated afterward in a
 * second transaction.
 */
@ActiveProfiles("test")
@SpringBootTest
@WithAllTestContainerInitializers
@WithJeapAuthenticationToken
// The legacy initiatePayment stays tested until it is removed together with its endpoint.
@SuppressWarnings("java:S5738")
class PaymentServiceIT {

    @Autowired
    PaymentService paymentService;

    @Autowired
    TestRepositories repos;

    @MockitoBean
    SaferpayClient saferpayClient;

    @MockitoBean
    TransactionalOutbox transactionalOutbox;

    private UUID testBusinessPartnerId;
    private UUID testOrderId;

    @BeforeEach
    void setUp() {
        // Clean up any leftover data - truncateTables handles FK order correctly
        // When not in @Transactional, TestTransaction.isActive() returns false, so it just does the deletes
        repos.truncateTables();

        // Create a unique business partner for this test to avoid unique constraint conflicts
        testBusinessPartnerId = UUID.randomUUID();
        var testPartner = businessPartnerA();
        testPartner.setId(testBusinessPartnerId);
        repos.businessPartner.saveAndFlush(testPartner);
        testOrderId = repos.order.saveAndFlush(OrderTestData.baseRegistrationOrder(testBusinessPartnerId)).getId();
    }

    @Test
    void initiatePayment_commitsPendingPaymentBeforeCallingSaferpay_thenPersistsSaferpayResult() throws Exception {
        when(saferpayClient.initialize(any())).thenAnswer(invocation -> {
            // At this point, the first transaction (creating the PENDING payment) must already be
            // committed - visible via a fresh repository read, before the Saferpay call happens.
            verifyPendingPaymentState();

            return new SaferpayInitializeResult(
                "token-xyz",
                "https://saferpay.example/redirect/xyz",
                Instant.now().plusSeconds(600)
            );
        });

        var response = paymentService.initiatePayment(
            new PaymentInitializationRequestDto(
                testBusinessPartnerId,
                testOrderId,
                ProductTypeDto.BASE_REGISTRATION,
                URI.create("https://portal.example.local/callback").toURL()
            )
        );

        var updated = repos.payment.findById(response.paymentId()).orElseThrow();
        assertThat(updated.getOrderId()).isEqualTo(testOrderId);
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(updated.getSaferpayToken()).isEqualTo("token-xyz");
        assertThat(updated.getSaferpayRedirectUrl()).isEqualTo("https://saferpay.example/redirect/xyz");
        assertThat(updated.getSaferpayExpiration()).isNotNull();
        assertThat(updated.getReturnUrl()).isEqualTo("https://portal.example.local/callback/" + response.paymentId());
    }

    @Test
    void initiatePayment_saferpayFails_marksPaymentFailedSoANewPaymentCanBeInitiated() throws Exception {
        var request = new PaymentInitializationRequestDto(
            testBusinessPartnerId,
            testOrderId,
            ProductTypeDto.BASE_REGISTRATION,
            URI.create("https://portal.example.local/callback").toURL()
        );
        when(saferpayClient.initialize(any()))
            .thenThrow(new IllegalStateException("saferpay down"))
            .thenReturn(new SaferpayInitializeResult("token-2", "https://saferpay.example/redirect/2", Instant.now()));

        assertThatThrownBy(() -> paymentService.initiatePayment(request)).isInstanceOf(IllegalStateException.class);
        assertThat(repos.payment.findAll()).extracting(Payment::getStatus).containsExactly(PaymentStatus.FAILED);

        paymentService.initiatePayment(request);

        assertThat(repos.payment.findAll())
            .extracting(Payment::getStatus)
            .containsExactlyInAnyOrder(PaymentStatus.FAILED, PaymentStatus.PENDING);
    }

    @Test
    void initiateOrderPayment_runningSession_returnsSamePaymentAndRedirect() throws Exception {
        prepareSaferpaySession();

        var first = initiateOrderPayment();
        var resumed = initiateOrderPayment();

        assertThat(first.created()).isTrue();
        assertThat(resumed.created()).isFalse();
        assertThat(resumed.payment().id()).isEqualTo(first.payment().id());
        assertThat(resumed.payment().redirectUrl()).isEqualTo("https://saferpay.example/new");
        assertThat(paymentService.getPayment(first.payment().id()).redirectUrl()).isEqualTo(
            first.payment().redirectUrl()
        );
        verify(saferpayClient, times(1)).initialize(any());
        verify(saferpayClient, never()).assertPayment(any());
    }

    @Test
    void initiateOrderPayment_parallelRequest_returnsInFlightAttemptWithoutAnotherInitialization() throws Exception {
        var initializing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(saferpayClient.initialize(any())).thenAnswer(_ -> {
            initializing.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return new SaferpayInitializeResult(
                "token",
                "https://saferpay.example/new",
                Instant.now().plusSeconds(600)
            );
        });

        try (var executor = new DelegatingSecurityContextExecutorService(Executors.newSingleThreadExecutor())) {
            var first = executor.submit(this::initiateOrderPayment);
            try {
                assertThat(initializing.await(10, TimeUnit.SECONDS)).isTrue();
                var concurrent = initiateOrderPayment();
                assertThat(concurrent.created()).isFalse();
                assertThat(concurrent.payment().redirectUrl()).isNull();
                release.countDown();
                assertThat(first.get(10, TimeUnit.SECONDS).payment().id()).isEqualTo(concurrent.payment().id());
            } finally {
                release.countDown();
            }
        }

        verify(saferpayClient, times(1)).initialize(any());
        assertThat(repos.payment.findAll()).hasSize(1);
    }

    @Test
    void initiateOrderPayment_expiredUnpaidSessionFinalizesBeforeStartingNewAttempt() throws Exception {
        var previous = expiredPayment();
        when(saferpayClient.assertPayment(any())).thenThrow(providerDecline("TRANSACTION_NOT_STARTED"));
        prepareSaferpaySession();

        var retry = initiateOrderPayment();

        assertThat(retry.created()).isTrue();
        assertThat(retry.payment().orderId()).isEqualTo(previous.getOrderId());
        assertThat(retry.payment().id()).isNotEqualTo(previous.getId());
        assertThat(repos.payment.findById(previous.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.FAILED);
        var calls = inOrder(saferpayClient);
        calls.verify(saferpayClient).assertPayment(any());
        calls.verify(saferpayClient).initialize(any());
    }

    @Test
    void initiateOrderPayment_expiredPaidSessionReturnsSucceededAndPublishesOnce() throws Exception {
        var previous = expiredPayment();
        when(saferpayClient.assertPayment(any())).thenReturn(
            createAssertResult("txn-789", "CAPTURED", 15_000L, "CHF", true, "VISA")
        );

        var result = initiateOrderPayment();
        var repeated = initiateOrderPayment();
        paymentService.finalizePayment(previous.getId());

        assertThat(result.created()).isFalse();
        assertThat(result.payment().id()).isEqualTo(previous.getId());
        assertThat(result.payment().status().name()).isEqualTo("SUCCEEDED");
        assertThat(result.payment().redirectUrl()).isNull();
        assertThat(repeated.payment().id()).isEqualTo(result.payment().id());
        verify(saferpayClient, times(1)).assertPayment(any());
        verify(saferpayClient, never()).initialize(any());
        verify(transactionalOutbox, times(1)).sendMessage(any(TiPaymentSucceededEvent.class), any(), anyString());
    }

    @Test
    void initiateOrderPayment_expiredSessionWithUnknownOutcomeDoesNotCreateANewPayment() {
        var previous = expiredPayment();
        when(saferpayClient.assertPayment(any())).thenThrow(providerDecline("TOKEN_EXPIRED"));

        assertThatThrownBy(this::initiateOrderPayment).isInstanceOf(PaymentFinalizationFailedException.class);

        assertThat(paymentService.getPayment(previous.getId()).redirectUrl()).isNull();
        assertThat(repos.payment.findById(previous.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(repos.payment.findAll()).hasSize(1);
        verify(saferpayClient, never()).initialize(any());
    }

    @Test
    void initiateOrderPayment_pendingPaymentOfAnotherOrder_isRefusedThroughTheRealIndexViolation() {
        var otherOrder = OrderTestData.baseRegistrationOrder(testBusinessPartnerId);
        otherOrder.settlePaid();
        otherOrder.markAsProvisioned();
        repos.order.saveAndFlush(otherOrder);
        var pendingOfOtherOrder = new Payment(
            UUID.randomUUID(),
            testBusinessPartnerId,
            otherOrder.getId(),
            "P-IT-OTHER",
            ProductType.BASE_REGISTRATION,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );
        repos.payment.saveAndFlush(pendingOfOtherOrder);

        assertThatThrownBy(this::initiateOrderPayment)
            .isInstanceOf(PaymentInitializationFailedException.class)
            .extracting(e -> ((PaymentInitializationFailedException) e).getErrorCode())
            .isEqualTo(BusinessExceptionErrorCode.PAYMENT_ALREADY_PENDING);
        assertThat(repos.payment.findAll()).hasSize(1);
        verify(saferpayClient, never()).initialize(any());
    }

    @Test
    void initiateOrderPayment_pendingNextToSucceeded_returnsTheSucceededPayment() throws Exception {
        var succeeded = createSucceededPayment();
        createPendingPaymentWithToken("legacy");

        var result = initiateOrderPayment();

        assertThat(result.created()).isFalse();
        assertThat(result.payment().id()).isEqualTo(succeeded.getId());
        verify(saferpayClient, never()).initialize(any());
    }

    @Test
    void initiateOrderPayment_attemptWhoseInitializationIsNotFinished_isReturnedWithoutRedirectUrl() throws Exception {
        var initializing = repos.payment.saveAndFlush(
            new Payment(
                UUID.randomUUID(),
                testBusinessPartnerId,
                testOrderId,
                "P-IT-INIT",
                ProductType.BASE_REGISTRATION,
                Amount.chf(15_000),
                "https://portal.example.local/callback"
            )
        );

        var result = initiateOrderPayment();

        assertThat(result.created()).isFalse();
        assertThat(result.payment().id()).isEqualTo(initializing.getId());
        assertThat(result.payment().redirectUrl()).isNull();
        verify(saferpayClient, never()).initialize(any());
        verify(saferpayClient, never()).assertPayment(any());
    }

    @Test
    void initiateOrderPayment_expiredSessionStillPendingAtSaferpay_isReturnedWithoutRedirectUrl() throws Exception {
        var previous = expiredPayment();
        when(saferpayClient.assertPayment(any())).thenReturn(
            createAssertResult("txn-pending", "PENDING", 15_000L, "CHF", true, "VISA")
        );

        var result = initiateOrderPayment();

        assertThat(result.created()).isFalse();
        assertThat(result.payment().id()).isEqualTo(previous.getId());
        assertThat(result.payment().redirectUrl()).isNull();
        assertThat(repos.payment.findById(previous.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(repos.payment.findAll()).hasSize(1);
        verify(saferpayClient, never()).initialize(any());
    }

    private OrderPaymentInitiation initiateOrderPayment() throws java.net.MalformedURLException {
        return paymentService.initiateOrderPayment(
            testBusinessPartnerId,
            testOrderId,
            ProductType.BASE_REGISTRATION,
            URI.create("https://portal.example.local/callback").toURL()
        );
    }

    private void prepareSaferpaySession() {
        when(saferpayClient.initialize(any())).thenReturn(
            new SaferpayInitializeResult("token", "https://saferpay.example/new", Instant.now().plusSeconds(600))
        );
    }

    private Payment expiredPayment() {
        var payment = createPendingPaymentWithToken("expired");
        payment.applySaferpayInitialization("expired", Instant.now().minusSeconds(600), "https://saferpay.example/old");
        return repos.payment.saveAndFlush(payment);
    }

    private static ExternalSystemException providerDecline(String errorName) {
        var body = """
            {"ErrorName":"%s"}
            """.formatted(errorName)
            .getBytes(StandardCharsets.UTF_8);
        var response = HttpClientErrorException.create(
            HttpStatus.PAYMENT_REQUIRED,
            "Assert failed",
            HttpHeaders.EMPTY,
            body,
            StandardCharsets.UTF_8
        );
        return new ExternalSystemException(
            "PaymentPage/Assert",
            ExternalSystem.SAFERPAY,
            response.getStatusCode(),
            response
        );
    }

    @Test
    void uniqueIndex_rejectsSecondPendingPaymentForSamePartnerAndProduct() {
        repos.payment.saveAndFlush(
            new Payment(
                UUID.randomUUID(),
                testBusinessPartnerId,
                testOrderId,
                "P-00000001",
                ProductType.BASE_REGISTRATION,
                Amount.chf(15_000),
                "https://portal.example.local/callback"
            )
        );
        var second = new Payment(
            UUID.randomUUID(),
            testBusinessPartnerId,
            testOrderId,
            "P-00000002",
            ProductType.BASE_REGISTRATION,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );

        // Checkout recovers only violations of the pending payment index.
        assertThatThrownBy(() -> repos.payment.saveAndFlush(second))
            .isInstanceOf(DataIntegrityViolationException.class)
            .hasStackTraceContaining("payment_business_partner_id_product_pending_key");
    }

    // ===== finalizePayment tests =====

    @Test
    void finalizePayment_successfulAssertAndCapture_marksPaymentSucceeded() {
        // Given: a payment with Saferpay token
        var payment = createPendingPaymentWithToken("token-123");
        var transactionId = "txn-456";

        // Mock Saferpay Assert response with AUTHORIZED status and correct amount/currency
        var assertResult = createAssertResult(transactionId, "AUTHORIZED", 15_000L, "CHF", true, "VISA");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        // Mock Saferpay Capture response with CAPTURED status
        var captureResult = createCaptureResult(transactionId, "CAPTURED");
        when(saferpayClient.captureTransaction(any())).thenReturn(captureResult);

        // When
        paymentService.finalizePayment(payment.getId());

        // Then: payment should be SUCCEEDED with all receipt data
        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(updated.getSaferpayTransactionId()).isEqualTo(transactionId);
        assertThat(updated.getPayedAt()).isNotNull();
        assertThat(updated.getPaymentMethod()).isEqualTo("VISA"); // from test data
        assertThat(updated.getHoldername()).isEqualTo("Max Mustermann");
        assertThat(updated.getLiabilityShift()).isTrue();
    }

    @Test
    void finalizePayment_assertAlreadyCaptured_skipsCaptureAndMarksSucceeded() {
        var payment = createPendingPaymentWithToken("token-123");
        var transactionId = "txn-456";
        var assertResult = createAssertResult(transactionId, "CAPTURED", 15_000L, "CHF", true, "VISA");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        paymentService.finalizePayment(payment.getId());

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(updated.getSaferpayTransactionId()).isEqualTo(transactionId);
        assertThat(updated.getPaymentMethod()).isEqualTo("VISA");
        assertThat(updated.getHoldername()).isEqualTo("Max Mustermann");
        verify(saferpayClient, never()).captureTransaction(any());
        verify(transactionalOutbox).sendMessage(any(TiPaymentSucceededEvent.class), any(), anyString());
        verify(transactionalOutbox).sendMessage(any(TiSendEmailCommand.class), any(), anyString());
    }

    @Test
    void finalizePayment_assertStillPending_keepsPaymentPending() {
        var payment = createPendingPaymentWithToken("token-123");
        var assertResult = createAssertResult("txn-456", "PENDING", 15_000L, "CHF", true, "TWINT");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        paymentService.finalizePayment(payment.getId());

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(updated.getSaferpayTransactionId()).isEqualTo("txn-456");
        verify(saferpayClient, never()).captureTransaction(any());
        verify(transactionalOutbox, never()).sendMessage(any(TiSendEmailCommand.class), any(), anyString());
    }

    @Test
    void finalizePayment_assertFails_keepsPaymentPending() {
        // Given: a payment with Saferpay token
        var payment = createPendingPaymentWithToken("token-123");

        // Mock Saferpay Assert to throw
        when(saferpayClient.assertPayment(any())).thenThrow(new IllegalStateException("saferpay down"));

        // When / Then
        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("Saferpay Assert failed");

        // Preserve the attempt when the provider result is unknown.
        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void finalizePayment_noSaferpayToken_marksPaymentFailedWithoutError() {
        // the Saferpay payment page was never opened, e.g. a demo payment
        var payment = repos.payment.saveAndFlush(
            PaymentTestData.pendingPayment(testBusinessPartnerId, testOrderId, "P-IT-NOTOKEN")
        );

        paymentService.finalizePayment(payment.getId());

        assertThat(repos.payment.findById(payment.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.FAILED);
        verify(saferpayClient, never()).assertPayment(any());
    }

    @Test
    void finalizePayment_assertReportsTransactionFailed_marksPaymentFailedWithoutError() {
        // Saferpay answers a client error when the payer cancelled or never finished the payment page
        var payment = createPendingPaymentWithToken("token-123");
        when(saferpayClient.assertPayment(any())).thenThrow(providerDecline("TRANSACTION_ABORTED"));

        paymentService.finalizePayment(payment.getId());

        assertThat(repos.payment.findById(payment.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void finalizePayment_assertUnauthorized_keepsPaymentPending() {
        // a rejected Saferpay login is a configuration problem somebody has to fix
        var payment = createPendingPaymentWithToken("token-123");
        when(saferpayClient.assertPayment(any())).thenThrow(
            new ExternalSystemException("PaymentPage/Assert", ExternalSystem.SAFERPAY, HttpStatus.UNAUTHORIZED)
        );

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId)).isInstanceOf(
            PaymentFinalizationFailedException.class
        );

        assertThat(repos.payment.findById(paymentId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void finalizePayment_assertReturnsNoTransaction_keepsPaymentPending() {
        var payment = createPendingPaymentWithToken("token-123");
        var assertResult = createAssertResultNullTransaction();
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("no transaction");

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void finalizePayment_assertReturnsTransactionWithoutAmount_callsCancelAndMarksFailed() {
        var payment = createPendingPaymentWithToken("token-123");
        // Transaction with null amount
        var transaction = new SaferpayTransaction(
            "txn-123",
            "AUTHORIZED",
            "PAYMENT",
            null, // null amount
            "CHF",
            Instant.now(),
            "order-123",
            "Acquirer",
            new SaferpayPaymentMeans(new SaferpayBrand("VISA"), null)
        );
        var liability = new SaferpayLiability(true);
        var assertResult = new SaferpayAssertResult(transaction, liability);
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("missing amount or currency");

        // Verify cancelTransaction was called to release authorization
        verify(saferpayClient).cancelTransaction(any());

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void finalizePayment_assertReturnsTransactionWithoutCurrency_callsCancelAndMarksFailed() {
        var payment = createPendingPaymentWithToken("token-123");
        // Transaction with null currencyCode
        var transaction = new SaferpayTransaction(
            "txn-123",
            "AUTHORIZED",
            "PAYMENT",
            new SaferpayAmount(15_000L, "CHF"),
            null, // null currencyCode
            Instant.now(),
            "order-123",
            "Acquirer",
            new SaferpayPaymentMeans(new SaferpayBrand("VISA"), null)
        );
        var liability = new SaferpayLiability(true);
        var assertResult = new SaferpayAssertResult(transaction, liability);
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("missing amount or currency");

        // Verify cancelTransaction was called to release authorization
        verify(saferpayClient).cancelTransaction(any());

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void finalizePayment_statusCanceled_marksPaymentFailedAndReturns() {
        var payment = createPendingPaymentWithToken("token-123");
        var assertResult = createAssertResult("txn-123", "CANCELED", 15_000L, "CHF", true, "VISA");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        // When - should NOT throw, just return
        paymentService.finalizePayment(payment.getId());

        // Then: payment should be FAILED
        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
        verify(transactionalOutbox, never()).sendMessage(any(TiSendEmailCommand.class), any(), anyString());
    }

    @Test
    void finalizePayment_amountMismatch_callsCancelAndMarksFailed() {
        var payment = createPendingPaymentWithToken("token-123");
        // Expected: 15000 (CHF 150.00), Actual: 20000 (mismatch)
        var assertResult = createAssertResult("txn-123", "AUTHORIZED", 20_000L, "CHF", true, "VISA");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("Amount mismatch");

        // Verify cancelTransaction was called to release authorization
        verify(saferpayClient).cancelTransaction(any());

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void finalizePayment_currencyMismatch_callsCancelAndMarksFailed() {
        var payment = createPendingPaymentWithToken("token-123");
        // Expected: CHF, Actual: EUR (mismatch)
        var assertResult = createAssertResult("txn-123", "AUTHORIZED", 15_000L, "EUR", true, "VISA");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("Currency mismatch");

        // Verify cancelTransaction was called to release authorization
        verify(saferpayClient).cancelTransaction(any());

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void finalizePayment_assertCapturedWithAmountMismatch_keepsPendingWithoutCancel() {
        var payment = createPendingPaymentWithToken("token-123");
        var paymentId = payment.getId();
        var assertResult = createAssertResult("txn-123", "CAPTURED", 20_000L, "CHF", true, "VISA");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("Amount mismatch");

        // A captured transaction must not be cancelled, and Capture is skipped as well
        verify(saferpayClient, never()).cancelTransaction(any());
        verify(saferpayClient, never()).captureTransaction(any());

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void finalizePayment_liabilityShiftFalse_with3DSMethod_callsCancelAndMarksFailed() {
        var payment = createPendingPaymentWithToken("token-123");
        // liabilityShift = false, paymentMethod = VISA (requires 3DS)
        var assertResult = createAssertResult("txn-123", "AUTHORIZED", 15_000L, "CHF", false, "VISA");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("Liability shift not achieved");

        // Verify cancelTransaction was called
        verify(saferpayClient).cancelTransaction(any());

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void finalizePayment_liabilityShiftFalse_without3DSMethod_ignoresLiabilityAndSucceeds() {
        var payment = createPendingPaymentWithToken("token-123");
        // liabilityShift = false, paymentMethod = TWINT (does not require 3DS)
        var assertResult = createAssertResult("txn-123", "AUTHORIZED", 15_000L, "CHF", false, "TWINT");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);
        when(saferpayClient.captureTransaction(any())).thenReturn(createCaptureResult("txn-123", "CAPTURED"));

        paymentService.finalizePayment(payment.getId());

        // Liability shift is not applicable to TWINT, so the payment is captured normally
        verify(saferpayClient, never()).cancelTransaction(any());
        verify(saferpayClient).captureTransaction(any());

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void finalizePayment_captureFails_throwsButDoesNotMarkFailed() {
        var payment = createPendingPaymentWithToken("token-123");
        var assertResult = createAssertResult("txn-123", "AUTHORIZED", 15_000L, "CHF", true, "VISA");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        // Capture throws
        when(saferpayClient.captureTransaction(any())).thenThrow(new IllegalStateException("capture failed"));

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("Capture failed");

        // Payment should NOT be marked FAILED (capture can be retried)
        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(updated.getSaferpayTransactionId()).isEqualTo("txn-123"); // transactionId was set
    }

    @Test
    void finalizePayment_captureReturnsNotCaptured_throws() {
        var payment = createPendingPaymentWithToken("token-123");
        var assertResult = createAssertResult("txn-123", "AUTHORIZED", 15_000L, "CHF", true, "VISA");
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        // Capture returns non-CAPTURED status
        var captureResult = createCaptureResult("txn-123", "AUTHORIZED"); // still AUTHORIZED, not CAPTURED
        when(saferpayClient.captureTransaction(any())).thenReturn(captureResult);

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("capture status is AUTHORIZED, expected CAPTURED");

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void finalizePayment_alreadySucceeded_skipsFinalization() {
        var payment = createSucceededPayment();
        var paymentId = payment.getId();

        paymentService.finalizePayment(paymentId);

        // Should not call Saferpay at all
        assertThat(repos.payment.findById(paymentId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void finalizePayment_alreadyFailed_skipsFinalization() {
        var payment = createFailedPayment();
        var paymentId = payment.getId();

        paymentService.finalizePayment(paymentId);

        // Should not call Saferpay at all
        assertThat(repos.payment.findById(paymentId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    // Helper methods

    private Payment createPendingPaymentWithToken(String token) {
        var payment = new Payment(
            UUID.randomUUID(),
            testBusinessPartnerId,
            testOrderId,
            "P-IT-" + UUID.randomUUID().toString().substring(0, 8),
            ProductType.BASE_REGISTRATION,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );
        payment.applySaferpayInitialization(token, Instant.now().plusSeconds(600), "https://saferpay.example/redirect");
        return repos.payment.saveAndFlush(payment);
    }

    private Payment createSucceededPayment() {
        var payment = new Payment(
            UUID.randomUUID(),
            testBusinessPartnerId,
            testOrderId,
            "P-IT-SUCCEEDED",
            ProductType.BASE_REGISTRATION,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );
        payment.applySaferpayInitialization(
            "token",
            Instant.now().plusSeconds(600),
            "https://saferpay.example/redirect"
        );
        payment.markAsSucceeded("txn-123", Instant.now(), "VISA", "Cardholder", true);
        return repos.payment.saveAndFlush(payment);
    }

    private Payment createFailedPayment() {
        var payment = new Payment(
            UUID.randomUUID(),
            testBusinessPartnerId,
            testOrderId,
            "P-IT-FAILED",
            ProductType.BASE_REGISTRATION,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );
        payment.markAsFailed();
        return repos.payment.saveAndFlush(payment);
    }

    private SaferpayAssertResult createAssertResult(
        String transactionId,
        String status,
        long amountValue,
        String currencyCode,
        boolean liabilityShift,
        String paymentMethod
    ) {
        var transaction = new SaferpayTransaction(
            transactionId,
            status,
            "PAYMENT",
            new SaferpayAmount(amountValue, currencyCode),
            currencyCode,
            Instant.now(),
            "order-123",
            "Acquirer",
            new SaferpayPaymentMeans(new SaferpayBrand(paymentMethod), "Max Mustermann")
        );
        var liability = new SaferpayLiability(liabilityShift);
        return new SaferpayAssertResult(transaction, liability);
    }

    private SaferpayAssertResult createAssertResultNullTransaction() {
        return new SaferpayAssertResult(null, null);
    }

    private SaferpayCaptureResult createCaptureResult(String transactionId, String status) {
        return new SaferpayCaptureResult(transactionId, status, Instant.now());
    }

    private void verifyPendingPaymentState() {
        var pendingPayments = repos.payment.findAll();
        assertThat(pendingPayments).hasSize(1).first().satisfies(verifyPendingPayment());
    }

    private java.util.function.Consumer<Payment> verifyPendingPayment() {
        return p ->
            assertThat(p)
                .extracting(Payment::getStatus, Payment::getSaferpayToken)
                .containsExactly(PaymentStatus.PENDING, null);
    }
}
