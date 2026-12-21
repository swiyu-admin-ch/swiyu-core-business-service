package ch.admin.bj.swiyu.core.business.modules.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceNotFoundException;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.SaferpayClient;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayAmount;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayTransaction;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayTransactionStatus;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderStatus;
import ch.admin.bj.swiyu.core.business.modules.order.domain.PaymentNotRequiredReason;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.OrderNotSettleableException;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Amount;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Payment;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.event.TiPaymentSucceededEventBuilder;
import ch.admin.bj.swiyu.core.business.modules.payment.service.PaymentService;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionStatus;
import ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.TrustOnboardingSubmissionTestData;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.messagetype.ti.TiOrderSettledEvent;
import ch.admin.bj.swiyu.messagetype.ti.TiPaymentSucceededEvent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@ActiveProfiles("test")
@SpringBootTest
@WithAllTestContainerInitializers
@WithJeapAuthenticationToken
class OrderPaymentSettlementIT {

    @Autowired
    TestRepositories repos;

    @Autowired
    OrderService orderService;

    @Autowired
    PaymentSucceededEventProcessor paymentSucceededProcessor;

    @Autowired
    OrderSettledEventProcessor orderSettledProcessor;

    @Autowired
    PaymentService paymentService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    SaferpayClient saferpayClient;

    @MockitoBean
    TransactionalOutbox outbox;

    private UUID partnerId;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
        partnerId = UUID.randomUUID();
        repos.businessPartner.saveAndFlush(BusinessEntityTestData.businessPartnerOfTypeBusiness(partnerId));
    }

    @Test
    void confirmedPaymentSettlesAndProvisioningDeliversOnce() {
        // GIVEN an order with a payment that Saferpay has not confirmed yet
        var order = saveOrder(ProductType.ADDITIONAL_DID);
        var payment = newPayment(order, ProductType.ADDITIONAL_DID);
        payment.applySaferpayInitialization("token", Instant.now().plusSeconds(600), "https://saferpay.example/pay");
        repos.payment.saveAndFlush(payment);

        // WHEN / THEN an early event cannot settle the order
        var earlyEvent = paymentEvent(payment.getId());
        assertThatThrownBy(() -> paymentSucceededProcessor.process(earlyEvent))
            .isInstanceOf(OrderNotSettleableException.class)
            .hasMessageContaining("has not succeeded");
        assertThat(loadedOrder(order).getStatus()).isEqualTo(OrderStatus.PAYMENT_REQUIRED);
        assertThat(repos.identifierEntry.findAll()).isEmpty();

        // GIVEN Saferpay confirms the payment
        when(saferpayClient.assertPayment(any())).thenReturn(
            new SaferpayAssertResult(
                new SaferpayTransaction(
                    "txn-7396",
                    SaferpayTransactionStatus.CAPTURED,
                    "PAYMENT",
                    new SaferpayAmount(15_000L, "CHF"),
                    "CHF",
                    Instant.now(),
                    payment.getReferenceId(),
                    "Acquirer",
                    null
                ),
                null
            )
        );

        // WHEN the payment is finalized
        paymentService.finalizePayment(payment.getId());

        // THEN the payment-succeeded event carries the payment ID as its idempotence ID
        var capturedPaymentEvent = ArgumentCaptor.forClass(TiPaymentSucceededEvent.class);
        verify(outbox).sendMessage(capturedPaymentEvent.capture(), any(), anyString());
        var event = capturedPaymentEvent.getValue();
        assertThat(event.getIdentity().getIdempotenceId()).isEqualTo(payment.getId().toString());
        assertThat(loadedOrder(order).getStatus()).isEqualTo(OrderStatus.PAYMENT_REQUIRED);

        // WHEN the event is delivered twice
        paymentSucceededProcessor.process(event);
        paymentSucceededProcessor.process(paymentEvent(payment.getId()));

        // THEN the order is settled once and its order-settled event is published once
        var settled = loadedOrder(order);
        assertThat(settled.getStatus()).isEqualTo(OrderStatus.SETTLED);
        assertThat(settled.isPaid()).isTrue();
        assertThat(settled.getVersion()).isEqualTo(order.getVersion() + 1);
        assertThat(settled.getAuditMetadata().getLastModifiedAt()).isAfter(
            order.getAuditMetadata().getLastModifiedAt()
        );
        assertThat(settled.getProvisionedAt()).isNull();

        var settledEvent = ArgumentCaptor.forClass(TiOrderSettledEvent.class);
        verify(outbox, times(1)).sendMessage(settledEvent.capture(), any(), anyString());

        // WHEN the order-settled event is delivered twice
        orderSettledProcessor.process(settledEvent.getValue());
        orderSettledProcessor.process(settledEvent.getValue());

        // THEN the product is provisioned once
        assertThat(loadedOrder(order).getProvisionedAt()).isNotNull();
        assertThat(repos.identifierEntry.findAll()).hasSize(1);
    }

    @Test
    void freeOrderRejectsPayment() {
        // GIVEN a free order that is already settled
        var order = new Order(UUID.randomUUID(), partnerId, ProductType.ADDITIONAL_DID);
        order.settleUnpaid(PaymentNotRequiredReason.GOVERNMENTAL);
        repos.order.saveAndFlush(order);

        // WHEN / THEN
        assertSettlementRefused(saveSucceededPayment(order), "SETTLED");

        assertThat(loadedOrder(order).isPaid()).isFalse();
    }

    @Test
    void alreadyPaidOrderRejectsAnotherSettlement() {
        // GIVEN an order that is already paid
        var order = new Order(UUID.randomUUID(), partnerId, ProductType.ADDITIONAL_DID);
        order.settlePaid();
        repos.order.saveAndFlush(order);

        // WHEN / THEN
        assertSettlementRefused(saveSucceededPayment(order), "SETTLED");
    }

    @Test
    void expiredOrderRejectsPayment() {
        // GIVEN an expired order
        var order = saveOrder(ProductType.ADDITIONAL_DID);
        jdbcTemplate.update(
            "UPDATE \"order\" SET status = 'EXPIRED', expired_at = CURRENT_TIMESTAMP WHERE id = ?",
            order.getId()
        );

        // WHEN / THEN
        assertSettlementRefused(saveSucceededPayment(order), "EXPIRED");

        assertThat(loadedOrder(order).getStatus()).isEqualTo(OrderStatus.EXPIRED);
    }

    @Test
    void timedOutTrustSubmissionRejectsPayment() {
        // GIVEN a trust order whose submission has timed out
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

        // WHEN / THEN
        assertSettlementRefused(saveSucceededPayment(order), "timed-out trust submission");

        assertThat(loadedOrder(order).getStatus()).isEqualTo(OrderStatus.PAYMENT_REQUIRED);
    }

    @Test
    void unknownPaymentIsRefused() {
        // GIVEN an event for a payment that is not stored
        var event = paymentEvent(UUID.randomUUID());

        // WHEN / THEN
        assertThatThrownBy(() -> paymentSucceededProcessor.process(event))
            .isInstanceOf(OrderNotSettleableException.class)
            .hasMessageContaining("does not exist");
        verify(outbox, never()).sendMessage(any(TiOrderSettledEvent.class), any(), anyString());
    }

    @Test
    void paymentForDifferentProductCannotSettleOrder() {
        // GIVEN a succeeded payment for another product than the order
        var order = saveOrder(ProductType.ADDITIONAL_DID);
        var payment = newPayment(order, ProductType.BASE_REGISTRATION);
        payment.markAsSucceeded("txn-7396", Instant.now(), "VISA", "Cardholder", true);
        repos.payment.saveAndFlush(payment);

        // WHEN / THEN
        assertSettlementRefused(payment, "does not match the product");

        assertThat(loadedOrder(order).getStatus()).isEqualTo(OrderStatus.PAYMENT_REQUIRED);
    }

    @Test
    void failedOutboxWriteRollsBackSettlementAndAllowsRedelivery() {
        // GIVEN a succeeded payment and an outbox that fails once
        var order = saveOrder(ProductType.ADDITIONAL_DID);
        var event = paymentEvent(saveSucceededPayment(order).getId());
        doThrow(new IllegalStateException("outbox unavailable"))
            .doNothing()
            .when(outbox)
            .sendMessage(any(TiOrderSettledEvent.class), any(), anyString());

        // WHEN / THEN the first delivery fails and leaves the order unchanged
        assertThatThrownBy(() -> paymentSucceededProcessor.process(event))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("outbox unavailable");
        assertThat(loadedOrder(order).getStatus()).isEqualTo(OrderStatus.PAYMENT_REQUIRED);

        // WHEN the event is delivered again
        paymentSucceededProcessor.process(event);

        // THEN the order is settled
        assertThat(loadedOrder(order).getStatus()).isEqualTo(OrderStatus.SETTLED);
    }

    @Test
    void simultaneousSettlementCallsPublishOnlyOneOrderEvent() throws Exception {
        // GIVEN two threads that wait to settle the same order with the same payment
        var order = saveOrder(ProductType.ADDITIONAL_DID);
        var payment = saveSucceededPayment(order);
        var start = new CountDownLatch(1);
        Callable<Boolean> settle = () -> {
            start.await();
            try {
                orderService.settleOrderPaid(payment.getId());
                return true;
            } catch (OrderNotSettleableException | ObjectOptimisticLockingFailureException e) {
                // the loser either sees the settled order or fails on the version check
                return false;
            }
        };

        try (var executor = new DelegatingSecurityContextExecutorService(Executors.newFixedThreadPool(2))) {
            var first = executor.submit(settle);
            var second = executor.submit(settle);

            // WHEN both start at the same time
            start.countDown();

            // THEN exactly one settles the order. Both calls finish within milliseconds; the timeout only
            // stops the test from hanging if a call blocks, it is not a wait.
            assertThat(
                List.of(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS))
            ).containsExactlyInAnyOrder(true, false);
        }
        verify(outbox, times(1)).sendMessage(any(TiOrderSettledEvent.class), any(), anyString());
    }

    @Test
    void eventWithoutPaymentIdIsRefused() {
        // GIVEN an event without payment ID
        var event = paymentEvent(UUID.randomUUID());
        event.getPayload().setPaymentId(null);

        // WHEN / THEN
        assertThatThrownBy(() -> paymentSucceededProcessor.process(event))
            .isInstanceOf(OrderNotSettleableException.class)
            .hasMessageContaining("no payment ID");
        verify(outbox, never()).sendMessage(any(TiOrderSettledEvent.class), any(), anyString());
    }

    /**
     * Data consistency, not access control: the event carries only a payment ID, so the service checks that the
     * stored payment and the order it references belong to the same business partner before it settles the order.
     */
    @Test
    void paymentOfAnotherPartnerCannotSettleOrder() {
        // GIVEN an order of one partner and a succeeded payment of another partner that references this order
        var otherPartnerId = UUID.randomUUID();
        repos.businessPartner.saveAndFlush(BusinessEntityTestData.businessPartnerOfTypeBusiness(otherPartnerId));
        var order = saveOrder(ProductType.ADDITIONAL_DID);
        var payment = new Payment(
            UUID.randomUUID(),
            otherPartnerId,
            order.getId(),
            "P-73960002",
            ProductType.ADDITIONAL_DID,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );
        payment.markAsSucceeded("txn-7396", Instant.now(), "VISA", "Cardholder", true);
        repos.payment.saveAndFlush(payment);

        // WHEN / THEN
        assertSettlementRefused(payment, "does not match the business partner");

        assertThat(loadedOrder(order).getStatus()).isEqualTo(OrderStatus.PAYMENT_REQUIRED);
    }

    @Test
    void trustOrderWithMissingSubmissionFailsAsTechnicalError() {
        // GIVEN a trust order whose submission does not exist
        var order = repos.order.saveAndFlush(
            new Order(UUID.randomUUID(), partnerId, ProductType.TRUST_REGISTRATION, UUID.randomUUID())
        );
        var event = paymentEvent(saveSucceededPayment(order).getId());

        // WHEN / THEN the error is not reported as an order that cannot be settled
        assertThatThrownBy(() -> paymentSucceededProcessor.process(event)).isInstanceOf(
            ResourceNotFoundException.class
        );
        verify(outbox, never()).sendMessage(any(TiOrderSettledEvent.class), any(), anyString());
        assertThat(loadedOrder(order).getStatus()).isEqualTo(OrderStatus.PAYMENT_REQUIRED);
    }

    private Order saveOrder(ProductType product) {
        return repos.order.saveAndFlush(new Order(UUID.randomUUID(), partnerId, product));
    }

    private Order loadedOrder(Order order) {
        return repos.order.findById(order.getId()).orElseThrow();
    }

    private static Payment newPayment(Order order, ProductType product) {
        return new Payment(
            UUID.randomUUID(),
            order.getBusinessPartnerId(),
            order.getId(),
            "P-73960001",
            product,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );
    }

    private Payment saveSucceededPayment(Order order) {
        var payment = newPayment(order, order.getProductType());
        payment.markAsSucceeded("txn-7396", Instant.now(), "VISA", "Cardholder", true);
        return repos.payment.saveAndFlush(payment);
    }

    private static TiPaymentSucceededEvent paymentEvent(UUID paymentId) {
        return TiPaymentSucceededEventBuilder.create().paymentId(paymentId).build();
    }

    private void assertSettlementRefused(Payment payment, String reason) {
        var event = paymentEvent(payment.getId());
        assertThatThrownBy(() -> paymentSucceededProcessor.process(event))
            .isInstanceOf(OrderNotSettleableException.class)
            .hasMessageContaining(reason);
        verify(outbox, never()).sendMessage(any(TiOrderSettledEvent.class), any(), anyString());
    }
}
