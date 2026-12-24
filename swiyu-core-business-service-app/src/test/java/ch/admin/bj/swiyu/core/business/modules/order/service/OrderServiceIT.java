package ch.admin.bj.swiyu.core.business.modules.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessDataIntegrityViolationException;
import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceNotFoundException;
import ch.admin.bj.swiyu.core.business.common.exceptions.ValidationException;
import ch.admin.bj.swiyu.core.business.modules.documents.domain.PartnerDocumentType;
import ch.admin.bj.swiyu.core.business.modules.order.api.OrderFilterDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.OrderStatusDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.PaymentNotRequiredReasonDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.PlaceOrderRequestDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.ProductNotAvailabilityReasonDto;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.ProductNotAvailableException;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.TrustSubmissionVersionConflictException;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.ProofOfPossession;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmission;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionStatus;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionType;
import ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData;
import ch.admin.bj.swiyu.core.business.test.PartnerDocumentTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.TrustOnboardingSubmissionTestData;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.messagetype.ti.TiOrderSettledEvent;
import java.net.MalformedURLException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@ActiveProfiles("test")
@SpringBootTest
@WithAllTestContainerInitializers
@WithJeapAuthenticationToken
class OrderServiceIT {

    private static final PlaceOrderRequestDto BASE_REGISTRATION = new PlaceOrderRequestDto(
        ProductTypeDto.BASE_REGISTRATION,
        null,
        null
    );
    private static final PlaceOrderRequestDto ADDITIONAL_DID = new PlaceOrderRequestDto(
        ProductTypeDto.ADDITIONAL_DID,
        null,
        null
    );

    @Autowired
    OrderService orderService;

    @Autowired
    TestRepositories repos;

    @Autowired
    OrderSettledEventProcessor orderSettledEventProcessor;

    @MockitoBean
    TransactionalOutbox transactionalOutbox;

    private UUID businessPartnerId;
    private UUID governmentalPartnerId;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
        businessPartnerId = UUID.randomUUID();
        governmentalPartnerId = UUID.randomUUID();
        repos.businessPartner.saveAndFlush(BusinessEntityTestData.businessPartnerOfTypeBusiness(businessPartnerId));
        repos.businessPartner.saveAndFlush(BusinessEntityTestData.businessPartnerOfTypeGov(governmentalPartnerId));
    }

    @Test
    void placeOrder_chargeableProduct_waitsForPayment_withoutEvent() {
        var order = orderService.placeOrder(businessPartnerId, ADDITIONAL_DID);

        assertThat(order.status()).isEqualTo(OrderStatusDto.PAYMENT_REQUIRED);
        assertThat(order.paid()).isFalse();
        assertThat(order.paymentNotRequiredReason()).isNull();
        verify(transactionalOutbox, never()).sendMessage(any(), any(), anyString());
    }

    @Test
    void placeOrder_freeProduct_isSettledAtOnce_andAnnounced() {
        var order = orderService.placeOrder(governmentalPartnerId, ADDITIONAL_DID);

        assertThat(order.status()).isEqualTo(OrderStatusDto.SETTLED);
        assertThat(order.paid()).isFalse();
        assertThat(order.paymentNotRequiredReason()).isEqualTo(PaymentNotRequiredReasonDto.GOVERNMENTAL);
        verify(transactionalOutbox).sendMessage(
            any(TiOrderSettledEvent.class),
            any(),
            eq(TiOrderSettledEvent.TypeRef.DEFAULT_TOPIC)
        );
    }

    @Test
    void placeOrder_freeBaseRegistration_provisionsThePartnerAndFirstDidSlotOnce() {
        var partnerId = UUID.randomUUID();
        repos.businessPartner.saveAndFlush(
            BusinessEntityTestData.unprovisionedBusinessPartner(
                BusinessEntityTestData.businessPartnerOfTypeGov(partnerId)
            )
        );

        var order = orderService.placeOrder(partnerId, BASE_REGISTRATION);

        assertThat(order.status()).isEqualTo(OrderStatusDto.SETTLED);
        assertThat(order.paid()).isFalse();
        assertThat(order.paymentNotRequiredReason()).isEqualTo(PaymentNotRequiredReasonDto.GOVERNMENTAL);
        assertThat(repos.order.findById(order.id()).orElseThrow().getProvisionedAt()).isNull();
        var event = ArgumentCaptor.forClass(TiOrderSettledEvent.class);
        verify(transactionalOutbox).sendMessage(event.capture(), any(), eq(TiOrderSettledEvent.TypeRef.DEFAULT_TOPIC));
        assertThat(event.getValue().getPayload().getOrderId()).isEqualTo(order.id());

        orderSettledEventProcessor.process(event.getValue());
        var provisionedAt = repos.order.findById(order.id()).orElseThrow().getProvisionedAt();
        assertThat(provisionedAt).isNotNull();
        assertThat(repos.businessPartner.findById(partnerId).orElseThrow().isProvisioned()).isTrue();
        assertThat(repos.identifierEntry.countByBusinessEntityId(partnerId)).isEqualTo(1);

        orderSettledEventProcessor.process(event.getValue());
        assertThat(repos.identifierEntry.countByBusinessEntityId(partnerId)).isEqualTo(1);
        assertThat(repos.order.findById(order.id()).orElseThrow().getProvisionedAt()).isEqualTo(provisionedAt);
    }

    @Test
    void placeOrder_secondOrderOfTheSameProduct_isRefused_anOtherProductIsNot() {
        var partnerId = UUID.randomUUID();
        repos.businessPartner.saveAndFlush(
            BusinessEntityTestData.unprovisionedBusinessPartner(
                BusinessEntityTestData.businessPartnerOfTypeBusiness(partnerId)
            )
        );
        var first = orderService.placeOrder(partnerId, BASE_REGISTRATION);

        assertThatThrownBy(() -> orderService.placeOrder(partnerId, BASE_REGISTRATION))
            .isInstanceOf(ProductNotAvailableException.class)
            .hasMessageContaining(ProductNotAvailabilityReasonDto.ORDER_IN_PROGRESS.name());

        assertThat(repos.order.findAll()).extracting(Order::getId).containsExactly(first.id());
        assertThat(
            orderService
                .getProductOffer(partnerId, ProductTypeDto.BASE_REGISTRATION, null)
                .availability()
                .inProgressOrderId()
        ).isEqualTo(first.id());
    }

    @Test
    void placeOrder_twoConcurrentClicksOnAFreeOrder_placeExactlyOneOrder() throws Exception {
        // The database index also protects free orders until delivery; the controller translates the conflict.
        var latch = new CountDownLatch(1);
        Callable<Object> click = () -> {
            latch.await();
            try {
                return orderService.placeOrder(governmentalPartnerId, ADDITIONAL_DID);
            } catch (ProductNotAvailableException | DataIntegrityViolationException e) {
                return e;
            }
        };
        var executor = new DelegatingSecurityContextExecutorService(Executors.newFixedThreadPool(2));
        List<Future<Object>> results = new ArrayList<>();
        try {
            results.add(executor.submit(click));
            results.add(executor.submit(click));
            latch.countDown();
            var outcomes = new ArrayList<Object>();
            for (var result : results) {
                outcomes.add(getResult(result));
            }

            assertThat(outcomes)
                .filteredOn(
                    outcome ->
                        outcome instanceof ProductNotAvailableException ||
                        outcome instanceof DataIntegrityViolationException
                )
                .hasSize(1);
        } finally {
            executor.shutdown();
        }
        assertThat(repos.order.findAll()).hasSize(1);
        verify(transactionalOutbox, times(1)).sendMessage(any(), any(), anyString());
    }

    @Test
    void placeOrder_trustRenewal_isFree_andTheSubmissionCannotBeOrderedTwice() {
        var submission = saveSubmission(governmentalPartnerId, TrustOnboardingSubmissionType.RENEWAL);
        var request = trustOrder(submission.getId(), submission.getVersion());

        var order = orderService.placeOrder(governmentalPartnerId, request);

        assertThat(order.status()).isEqualTo(OrderStatusDto.SETTLED);
        assertThat(order.trustOnboardingSubmissionId()).isEqualTo(submission.getId());
        // settled, so not "open" - and still the submission must not get a second order
        assertThatThrownBy(() -> orderService.placeOrder(governmentalPartnerId, request))
            .isInstanceOf(ProductNotAvailableException.class)
            .hasMessageContaining(ProductNotAvailabilityReasonDto.ORDER_IN_PROGRESS.name());
    }

    @Test
    void placeOrder_trustRenewalOfABusinessPartner_isFreeBecauseItIsARenewal() {
        var submission = saveSubmission(businessPartnerId, TrustOnboardingSubmissionType.RENEWAL);

        var order = orderService.placeOrder(businessPartnerId, trustOrder(submission.getId(), submission.getVersion()));

        assertThat(order.paymentNotRequiredReason()).isEqualTo(PaymentNotRequiredReasonDto.RENEWAL);
    }

    @Test
    void placeOrder_staleSubmissionVersion_isRefused() {
        var submission = saveSubmission(businessPartnerId, TrustOnboardingSubmissionType.REGISTRATION);
        var stale = trustOrder(submission.getId(), submission.getVersion() - 1);

        assertThatThrownBy(() -> orderService.placeOrder(businessPartnerId, stale)).isInstanceOf(
            TrustSubmissionVersionConflictException.class
        );
        assertThat(repos.order.findAll()).isEmpty();
    }

    @Test
    void placeOrder_timedOutSubmission_isNotSubmittable() {
        // the submission DTO shows a timed-out submission as UNSUBMITTED; it must not be paid for anyway
        var submission = repos.trustOnboardingSubmission.saveAndFlush(
            TrustOnboardingSubmissionTestData.trustOnboardingSubmission(
                UUID.randomUUID(),
                businessPartnerId,
                TrustOnboardingSubmissionStatus.UNSUBMITTED_TIMEOUT
            )
        );
        var request = trustOrder(submission.getId(), submission.getVersion());

        assertThatThrownBy(() -> orderService.placeOrder(businessPartnerId, request))
            .isInstanceOf(ProductNotAvailableException.class)
            .hasMessageContaining(ProductNotAvailabilityReasonDto.SUBMISSION_NOT_SUBMITTABLE.name());
    }

    @Test
    void placeOrder_incompleteSubmission_isRefusedBeforeAnythingIsOrdered() {
        var submission = saveIncompleteSubmission(businessPartnerId, TrustOnboardingSubmissionType.REGISTRATION);
        var request = trustOrder(submission.getId(), submission.getVersion());

        assertThatThrownBy(() -> orderService.placeOrder(businessPartnerId, request))
            .isInstanceOf(ValidationException.class)
            .hasMessageContaining("declarationOfIntent");
        assertThat(repos.order.findAll()).isEmpty();
    }

    @Test
    void initiateOrderPayment_incompleteSubmission_isRefusedBeforeSaferpayIsCalled() throws MalformedURLException {
        var submission = saveIncompleteSubmission(businessPartnerId, TrustOnboardingSubmissionType.REGISTRATION);
        var order = repos.order.saveAndFlush(
            new Order(UUID.randomUUID(), businessPartnerId, ProductType.TRUST_REGISTRATION, submission.getId())
        );
        var orderId = order.getId();
        var returnUrl = URI.create("https://portal.example/return").toURL();

        assertThatThrownBy(() -> orderService.initiateOrderPayment(businessPartnerId, orderId, returnUrl)).isInstanceOf(
            ValidationException.class
        );
        assertThat(repos.payment.findAll()).isEmpty();
    }

    @Test
    void placeOrder_submissionOfAnotherPartner_isNotFound() {
        var submission = saveSubmission(governmentalPartnerId, TrustOnboardingSubmissionType.REGISTRATION);
        var request = trustOrder(submission.getId(), submission.getVersion());

        assertThatThrownBy(() -> orderService.placeOrder(businessPartnerId, request)).isInstanceOf(
            ResourceNotFoundException.class
        );
    }

    @Test
    void placeOrder_trustWithoutSubmission_isRejected() {
        var request = new PlaceOrderRequestDto(ProductTypeDto.TRUST_REGISTRATION, null, null);

        assertThatThrownBy(() -> orderService.placeOrder(businessPartnerId, request)).isInstanceOf(
            BusinessDataIntegrityViolationException.class
        );
    }

    @Test
    void getOrder_ofAnotherPartner_isNotFound() {
        var order = orderService.placeOrder(businessPartnerId, ADDITIONAL_DID);
        var orderId = order.id();

        assertThat(orderService.getOrder(businessPartnerId, orderId).id()).isEqualTo(orderId);
        assertThatThrownBy(() -> orderService.getOrder(governmentalPartnerId, orderId)).isInstanceOf(
            ResourceNotFoundException.class
        );
    }

    @Test
    void searchOrders_onlyTheOwnOrders_filteredByStatusAndOpenOnly() {
        var paymentRequired = orderService.placeOrder(businessPartnerId, ADDITIONAL_DID);
        var submission = saveSubmission(businessPartnerId, TrustOnboardingSubmissionType.RENEWAL);
        var settledTrust = orderService.placeOrder(
            businessPartnerId,
            trustOrder(submission.getId(), submission.getVersion())
        );
        orderService.placeOrder(governmentalPartnerId, ADDITIONAL_DID);

        var all = orderService.searchOrders(businessPartnerId, filter(null, false), PageRequest.of(0, 20));
        var settled = orderService.searchOrders(
            businessPartnerId,
            filter(List.of(OrderStatusDto.SETTLED), false),
            PageRequest.of(0, 20)
        );
        var open = orderService.searchOrders(businessPartnerId, filter(null, true), PageRequest.of(0, 20));

        assertThat(all.getContent())
            .extracting(o -> o.id())
            .containsExactlyInAnyOrder(paymentRequired.id(), settledTrust.id());
        assertThat(settled.getContent())
            .extracting(o -> o.id())
            .containsExactly(settledTrust.id());
        // a settled trust order is never open
        assertThat(open.getContent())
            .extracting(o -> o.id())
            .containsExactly(paymentRequired.id());
    }

    /** A complete submission: it has a declaration of intent and valid proofs, so it could be submitted. */
    private TrustOnboardingSubmission saveSubmission(UUID partnerId, TrustOnboardingSubmissionType type) {
        var submission = saveIncompleteSubmission(partnerId, type);
        var document = repos.partnerDocuments.saveAndFlush(
            PartnerDocumentTestData.partnerDocumemt(
                partnerId,
                PartnerDocumentType.TRUST_ONBOARDING_DECLARATION_OF_INTENT,
                submission.getId()
            )
        );
        submission.updateDeclarationOfIntent(TrustOnboardingSubmissionTestData.declarationOfIntent(document.getId()));
        submission.submitProofOfPossessions(
            submission.getProofOfPossessions().stream().map(ProofOfPossession::toValid).toList()
        );
        return repos.trustOnboardingSubmission.saveAndFlush(submission);
    }

    /** A submission without a declaration of intent and with unproven DIDs: it cannot be submitted. */
    private TrustOnboardingSubmission saveIncompleteSubmission(UUID partnerId, TrustOnboardingSubmissionType type) {
        return repos.trustOnboardingSubmission.saveAndFlush(
            TrustOnboardingSubmissionTestData.trustOnboardingSubmission(UUID.randomUUID(), partnerId, type)
        );
    }

    private static PlaceOrderRequestDto trustOrder(UUID submissionId, Long version) {
        return new PlaceOrderRequestDto(ProductTypeDto.TRUST_REGISTRATION, submissionId, version);
    }

    private static OrderFilterDto filter(List<OrderStatusDto> statuses, Boolean openOnly) {
        return new OrderFilterDto(null, statuses, null, openOnly);
    }

    private static Object getResult(Future<Object> future) throws InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }
}
