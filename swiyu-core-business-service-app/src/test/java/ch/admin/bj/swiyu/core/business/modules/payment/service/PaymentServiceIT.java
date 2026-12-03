package ch.admin.bj.swiyu.core.business.modules.payment.service;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerA;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.SaferpayClient;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayAmount;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayBrand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayLiability;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayPaymentMeans;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayTransaction;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCaptureResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayInitializeResult;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentInitializationRequestDto;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Amount;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Payment;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentStatus;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.payment.exceptions.PaymentFinalizationFailedException;
import ch.admin.bj.swiyu.core.business.modules.payment.exceptions.PaymentRetryNotAllowedException;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Verifies the two-phase-transaction design: the PENDING payment is fully committed (visible to a
 * fresh repository read) before the Saferpay call happens, and the row is updated afterward in a
 * second transaction.
 */
@ActiveProfiles("test")
@SpringBootTest
@WithAllTestContainerInitializers
@WithJeapAuthenticationToken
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
                ProductTypeDto.BASE_REGISTRATION,
                URI.create("https://portal.example.local/callback").toURL()
            )
        );

        var updated = repos.payment.findById(response.paymentId()).orElseThrow();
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
    void retryPayment_failedPayment_createsNewPendingPaymentAndKeepsTheFailedOne() {
        var previousId = UUID.randomUUID();
        var previous = new Payment(
            previousId,
            testBusinessPartnerId,
            "P-00000003",
            ProductType.BASE_REGISTRATION,
            Amount.chf(20_000),
            "https://portal.example.local/callback/" + previousId
        );
        previous.markAsFailed();
        repos.payment.saveAndFlush(previous);
        when(saferpayClient.initialize(any())).thenReturn(
            new SaferpayInitializeResult(
                "token-retry",
                "https://saferpay.example/redirect/retry",
                Instant.now().plusSeconds(600)
            )
        );

        var response = paymentService.retryPayment(previousId, testBusinessPartnerId);

        var created = repos.payment.findById(response.paymentId()).orElseThrow();
        assertThat(created.getId()).isNotEqualTo(previousId);
        assertThat(created.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(created.getProduct()).isEqualTo(ProductType.BASE_REGISTRATION);
        assertThat(created.getAmount().getValue()).isEqualTo(20_000L);
        assertThat(created.getSaferpayToken()).isEqualTo("token-retry");
        assertThat(created.getReturnUrl()).isEqualTo("https://portal.example.local/callback/" + created.getId());
        assertThat(repos.payment.findById(previousId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(repos.payment.findAll()).hasSize(2);
    }

    @Test
    void retryPayment_pendingPayment_isRejectedAndCreatesNoSecondPayment() {
        var pendingId = UUID.randomUUID();
        repos.payment.saveAndFlush(
            new Payment(
                pendingId,
                testBusinessPartnerId,
                "P-00000004",
                ProductType.BASE_REGISTRATION,
                Amount.chf(15_000),
                "https://portal.example.local/callback/" + pendingId
            )
        );

        assertThatThrownBy(() -> paymentService.retryPayment(pendingId, testBusinessPartnerId)).isInstanceOf(
            PaymentRetryNotAllowedException.class
        );

        assertThat(repos.payment.findAll()).hasSize(1);
    }

    @Test
    void uniqueIndex_rejectsSecondPendingPaymentForSameBusinessPartnerAndProduct() {
        repos.payment.saveAndFlush(
            new Payment(
                UUID.randomUUID(),
                testBusinessPartnerId,
                "P-00000001",
                ProductType.BASE_REGISTRATION,
                Amount.chf(15_000),
                "https://portal.example.local/callback"
            )
        );
        var second = new Payment(
            UUID.randomUUID(),
            testBusinessPartnerId,
            "P-00000002",
            ProductType.BASE_REGISTRATION,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );

        // the index name in the message is what PaymentService relies on to detect this case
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
        verify(transactionalOutbox).sendMessage(any(), any(), any());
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
    }

    @Test
    void finalizePayment_assertFails_marksPaymentFailedAndThrows() {
        // Given: a payment with Saferpay token
        var payment = createPendingPaymentWithToken("token-123");

        // Mock Saferpay Assert to throw
        when(saferpayClient.assertPayment(any())).thenThrow(new IllegalStateException("saferpay down"));

        // When / Then
        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("Saferpay Assert failed");

        // Payment should be FAILED (persisted in separate transaction)
        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void finalizePayment_missingSaferpayToken_marksPaymentFailedAndThrows() {
        var payment = new Payment(
            UUID.randomUUID(),
            testBusinessPartnerId,
            "P-IT-NO-TOKEN",
            ProductType.BASE_REGISTRATION,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );
        var paymentId = payment.getId();
        repos.payment.saveAndFlush(payment);

        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("no Saferpay token");

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
        verify(saferpayClient, never()).assertPayment(any());
    }

    @Test
    void finalizePayment_assertReturnsNoTransaction_marksPaymentFailedAndThrows() {
        var payment = createPendingPaymentWithToken("token-123");
        var assertResult = createAssertResultNullTransaction();
        when(saferpayClient.assertPayment(any())).thenReturn(assertResult);

        var paymentId = payment.getId();
        assertThatThrownBy(() -> paymentService.finalizePayment(paymentId))
            .isInstanceOf(PaymentFinalizationFailedException.class)
            .hasMessageContaining("no transaction");

        var updated = repos.payment.findById(payment.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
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
    void finalizePayment_assertCapturedWithAmountMismatch_marksFailedWithoutCancel() {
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
        assertThat(updated.getStatus()).isEqualTo(PaymentStatus.FAILED);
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
