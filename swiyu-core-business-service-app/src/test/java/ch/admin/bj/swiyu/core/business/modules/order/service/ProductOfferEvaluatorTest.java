package ch.admin.bj.swiyu.core.business.modules.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.admin.bj.swiyu.core.business.common.api.ApiObjectDto;
import ch.admin.bj.swiyu.core.business.common.api.CountLimitDto;
import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.common.config.FunctionalityProperties;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.identifier.api.IdentifierEntryLimitsDto;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryService;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.order.api.PaymentNotRequiredReasonDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.ProductNotAvailabilityReasonDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.ProductOfferDto;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderRepository;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderStatus;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmissionDto;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmissionStatusDto;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmissionTypeDto;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProductOfferEvaluatorTest {

    private static final UUID PARTNER_ID = UUID.fromString("3b0f7e1c-2a4d-4c6e-8f10-1a2b3c4d5e6f");
    private static final UUID SUBMISSION_ID = UUID.fromString("9c8b7a6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d");

    private final BusinessPartnerService businessPartnerService = mock(BusinessPartnerService.class);
    private final IdentifierEntryService identifierEntryService = mock(IdentifierEntryService.class);
    private final OrderRepository orderRepository = mock(OrderRepository.class);

    private ProductOfferEvaluator evaluator;

    @BeforeEach
    void setUp() {
        evaluator = evaluator(true);
        // a provisioned business partner without orders, with room for more identifiers
        when(businessPartnerService.isProvisioned(PARTNER_ID)).thenReturn(true);
        when(businessPartnerService.isGovernmental(PARTNER_ID)).thenReturn(false);
        when(orderRepository.findOpenOrders(any(), any())).thenReturn(List.of());
        when(orderRepository.findFirstByTrustOnboardingSubmissionIdAndStatusNot(any(), any())).thenReturn(
            Optional.empty()
        );
        givenIdentifierCount(3, 100);
    }

    @Test
    void openOrderOfTheProduct_isInProgress_withItsId() {
        var openOrder = new Order(UUID.randomUUID(), PARTNER_ID, ProductType.ADDITIONAL_DID);
        when(orderRepository.findOpenOrders(PARTNER_ID, ProductType.ADDITIONAL_DID)).thenReturn(List.of(openOrder));

        var offer = evaluator.evaluate(PARTNER_ID, ProductTypeDto.ADDITIONAL_DID, null, false);

        assertNotAvailable(offer, ProductNotAvailabilityReasonDto.ORDER_IN_PROGRESS);
        assertThat(offer.availability().inProgressOrderId()).isEqualTo(openOrder.getId());
    }

    @Test
    void baseRegistration_unprovisionedPartner_isAvailable() {
        when(businessPartnerService.isProvisioned(PARTNER_ID)).thenReturn(false);

        assertAvailable(evaluator.evaluate(PARTNER_ID, ProductTypeDto.BASE_REGISTRATION, null, false));
    }

    @Test
    void baseRegistration_provisionedPartner_isAlreadyProvisioned() {
        assertNotAvailable(
            evaluator.evaluate(PARTNER_ID, ProductTypeDto.BASE_REGISTRATION, null, false),
            ProductNotAvailabilityReasonDto.PRODUCT_ALREADY_PROVISIONED
        );
    }

    @Test
    void additionalDid_unprovisionedPartner_needsTheRegistrationFirst() {
        when(businessPartnerService.isProvisioned(PARTNER_ID)).thenReturn(false);

        assertNotAvailable(
            evaluator.evaluate(PARTNER_ID, ProductTypeDto.ADDITIONAL_DID, null, false),
            ProductNotAvailabilityReasonDto.REGISTRATION_NOT_COMPLETED
        );
    }

    @Test
    void additionalDid_limitReached_isNotAvailable() {
        givenIdentifierCount(100, 100);

        assertNotAvailable(
            evaluator.evaluate(PARTNER_ID, ProductTypeDto.ADDITIONAL_DID, null, false),
            ProductNotAvailabilityReasonDto.OBJECT_COUNT_LIMIT_REACHED
        );
    }

    @Test
    void additionalDid_roomUnderTheLimit_isAvailable() {
        givenIdentifierCount(99, 100);

        assertAvailable(evaluator.evaluate(PARTNER_ID, ProductTypeDto.ADDITIONAL_DID, null, false));
    }

    @Test
    void trustRegistration_unprovisionedPartner_needsTheRegistrationFirst() {
        when(businessPartnerService.isProvisioned(PARTNER_ID)).thenReturn(false);

        assertNotAvailable(
            evaluator.evaluate(PARTNER_ID, ProductTypeDto.TRUST_REGISTRATION, submission(null), false),
            ProductNotAvailabilityReasonDto.REGISTRATION_NOT_COMPLETED
        );
    }

    @Test
    void trustRegistration_unsubmittedSubmission_isAvailable() {
        assertAvailable(evaluator.evaluate(PARTNER_ID, ProductTypeDto.TRUST_REGISTRATION, submission(null), false));
    }

    @Test
    void trustRegistration_submittedBefore_isAResubmissionWithoutOrder() {
        // back to UNSUBMITTED after an information request, but submitted once already
        var submission = submission(Instant.now().minusSeconds(3600));

        assertNotAvailable(
            evaluator.evaluate(PARTNER_ID, ProductTypeDto.TRUST_REGISTRATION, submission, false),
            ProductNotAvailabilityReasonDto.PRODUCT_ALREADY_PROVISIONED
        );
    }

    @Test
    void trustRegistration_timedOutSubmission_isNotSubmittable() {
        // the DTO shows a timed-out submission as UNSUBMITTED, so the evaluator has to ask the trust module
        var submission = submission(null);

        assertNotAvailable(
            evaluator.evaluate(PARTNER_ID, ProductTypeDto.TRUST_REGISTRATION, submission, true),
            ProductNotAvailabilityReasonDto.SUBMISSION_NOT_SUBMITTABLE
        );
    }

    @Test
    void trustRegistration_settledOrderOfTheSubmission_blocksASecondOrder() {
        // a settled trust order is not "open", but the submission must not be ordered twice
        var settled = new Order(UUID.randomUUID(), PARTNER_ID, ProductType.TRUST_REGISTRATION, SUBMISSION_ID);
        when(
            orderRepository.findFirstByTrustOnboardingSubmissionIdAndStatusNot(SUBMISSION_ID, OrderStatus.EXPIRED)
        ).thenReturn(Optional.of(settled));

        var offer = evaluator.evaluate(PARTNER_ID, ProductTypeDto.TRUST_REGISTRATION, submission(null), false);

        assertNotAvailable(offer, ProductNotAvailabilityReasonDto.ORDER_IN_PROGRESS);
        assertThat(offer.availability().inProgressOrderId()).isEqualTo(settled.getId());
    }

    @Test
    void trustRegistration_settledOrderOfASubmittedSubmission_isAlreadyProvisioned() {
        // after the first submit the settled order no longer blocks: the portal must take the resubmit path
        var settled = new Order(UUID.randomUUID(), PARTNER_ID, ProductType.TRUST_REGISTRATION, SUBMISSION_ID);
        when(
            orderRepository.findFirstByTrustOnboardingSubmissionIdAndStatusNot(SUBMISSION_ID, OrderStatus.EXPIRED)
        ).thenReturn(Optional.of(settled));

        var offer = evaluator.evaluate(
            PARTNER_ID,
            ProductTypeDto.TRUST_REGISTRATION,
            submission(Instant.now().minusSeconds(3600)),
            false
        );

        assertNotAvailable(offer, ProductNotAvailabilityReasonDto.PRODUCT_ALREADY_PROVISIONED);
        assertThat(offer.availability().inProgressOrderId()).isNull();
    }

    @Test
    void trustRegistration_submittedSubmission_isAResubmission() {
        var submission = submission(Instant.now());
        when(submission.status()).thenReturn(TrustOnboardingSubmissionStatusDto.SUBMITTED);

        assertNotAvailable(
            evaluator.evaluate(PARTNER_ID, ProductTypeDto.TRUST_REGISTRATION, submission, false),
            ProductNotAvailabilityReasonDto.PRODUCT_ALREADY_PROVISIONED
        );
    }

    @Test
    void payment_governmentalPartner_isFree() {
        when(businessPartnerService.isGovernmental(PARTNER_ID)).thenReturn(true);

        assertFree(
            evaluator.evaluate(PARTNER_ID, ProductTypeDto.ADDITIONAL_DID, null, false),
            PaymentNotRequiredReasonDto.GOVERNMENTAL
        );
    }

    @Test
    void payment_disabledOnTheStage_isFree() {
        assertFree(
            evaluator(false).evaluate(PARTNER_ID, ProductTypeDto.ADDITIONAL_DID, null, false),
            PaymentNotRequiredReasonDto.PAYMENT_DISABLED
        );
    }

    @Test
    void payment_trustRenewal_isFree() {
        var renewal = submission(null);
        when(renewal.type()).thenReturn(TrustOnboardingSubmissionTypeDto.RENEWAL);

        assertFree(
            evaluator.evaluate(PARTNER_ID, ProductTypeDto.TRUST_REGISTRATION, renewal, false),
            PaymentNotRequiredReasonDto.RENEWAL
        );
    }

    @Test
    void payment_businessPartner_isRequired_evenWhenTheProductIsNotAvailable() {
        var offer = evaluator.evaluate(PARTNER_ID, ProductTypeDto.BASE_REGISTRATION, null, false);

        assertThat(offer.availability().available()).isFalse();
        assertThat(offer.payment().required()).isTrue();
        assertThat(offer.payment().notRequiredReason()).isNull();
    }

    private ProductOfferEvaluator evaluator(boolean paymentEnabled) {
        return new ProductOfferEvaluator(
            businessPartnerService,
            identifierEntryService,
            orderRepository,
            new FunctionalityProperties(true, paymentEnabled)
        );
    }

    private void givenIdentifierCount(long current, long max) {
        when(identifierEntryService.getLimits(PARTNER_ID)).thenReturn(
            new IdentifierEntryLimitsDto(new CountLimitDto(ApiObjectDto.IDENTIFIER_ENTRY, current, max))
        );
    }

    /** An UNSUBMITTED registration submission of the partner, submitted before at the given time (null = never). */
    private static TrustOnboardingSubmissionDto submission(Instant submittedAt) {
        var submission = mock(TrustOnboardingSubmissionDto.class);
        when(submission.id()).thenReturn(SUBMISSION_ID);
        when(submission.partnerId()).thenReturn(PARTNER_ID);
        when(submission.type()).thenReturn(TrustOnboardingSubmissionTypeDto.REGISTRATION);
        when(submission.status()).thenReturn(TrustOnboardingSubmissionStatusDto.UNSUBMITTED);
        when(submission.submittedAt()).thenReturn(submittedAt);
        return submission;
    }

    private static void assertAvailable(ProductOfferDto offer) {
        assertThat(offer.availability().available()).isTrue();
        assertThat(offer.availability().notAvailableReason()).isNull();
    }

    private static void assertNotAvailable(ProductOfferDto offer, ProductNotAvailabilityReasonDto reason) {
        assertThat(offer.availability().available()).isFalse();
        assertThat(offer.availability().notAvailableReason()).isEqualTo(reason);
    }

    private static void assertFree(ProductOfferDto offer, PaymentNotRequiredReasonDto reason) {
        assertThat(offer.payment().required()).isFalse();
        assertThat(offer.payment().notRequiredReason()).isEqualTo(reason);
    }
}
