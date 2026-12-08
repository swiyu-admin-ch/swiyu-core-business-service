package ch.admin.bj.swiyu.core.business.modules.order.service;

import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.common.config.FunctionalityProperties;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryService;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.order.api.PaymentNotRequiredReasonDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.ProductNotAvailabilityReasonDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.ProductOfferAvailabilityDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.ProductOfferDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.ProductOfferPaymentRequirementDto;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderRepository;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderStatus;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmissionDto;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmissionStatusDto;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Evaluates whether a partner can order a product now and whether it has to be paid. It only reads.
 * Availability and payment are independent: payment is evaluated even when the product is not available. The trust
 * submission is read by OrderService and passed in (null for BASE_REGISTRATION and ADDITIONAL_DID).
 */
@Component
@RequiredArgsConstructor
class ProductOfferEvaluator {

    private final BusinessPartnerService businessPartnerService;
    private final IdentifierEntryService identifierEntryService;
    private final OrderRepository orderRepository;
    private final FunctionalityProperties functionalityProperties;

    /**
     * @param submission the trust submission of a TRUST_REGISTRATION order, null for the other products
     * @param submissionTimedOut whether that submission timed out; its DTO shows it as UNSUBMITTED
     */
    ProductOfferDto evaluate(
        UUID businessPartnerId,
        ProductTypeDto productType,
        TrustOnboardingSubmissionDto submission,
        boolean submissionTimedOut
    ) {
        return new ProductOfferDto(
            productType,
            evaluateAvailability(businessPartnerId, productType, submission, submissionTimedOut),
            evaluatePayment(businessPartnerId, productType, submission)
        );
    }

    /**
     * The availability rules, checked from top to bottom; the first one that applies decides:
     * 1. an order of this product is in progress: ORDER_IN_PROGRESS, with the order to resume;
     * 2. base registration: available until the partner is provisioned;
     * 3. additional DID and trust registration: only for a provisioned partner, then the rules of the product.
     */
    private ProductOfferAvailabilityDto evaluateAvailability(
        UUID businessPartnerId,
        ProductTypeDto productType,
        TrustOnboardingSubmissionDto submission,
        boolean submissionTimedOut
    ) {
        var orderInProgress = findOrderInProgress(businessPartnerId, productType, submission);
        if (orderInProgress.isPresent()) {
            return notAvailable(ProductNotAvailabilityReasonDto.ORDER_IN_PROGRESS, orderInProgress.get().getId());
        }
        var provisioned = businessPartnerService.isProvisioned(businessPartnerId);
        return switch (productType) {
            case BASE_REGISTRATION -> provisioned
                ? notAvailable(ProductNotAvailabilityReasonDto.PRODUCT_ALREADY_PROVISIONED)
                : available();
            case ADDITIONAL_DID -> provisioned
                ? evaluateAdditionalDid(businessPartnerId)
                : notAvailable(ProductNotAvailabilityReasonDto.REGISTRATION_NOT_COMPLETED);
            case TRUST_REGISTRATION -> provisioned
                ? evaluateTrustRegistration(submission, submissionTimedOut)
                : notAvailable(ProductNotAvailabilityReasonDto.REGISTRATION_NOT_COMPLETED);
        };
    }

    /**
     * The open order of the product. For a trust submission that was never submitted also its settled order: a settled
     * trust order is not "open", but the submission must not get a second order. Once the submission was submitted,
     * its settled order no longer blocks, so the product rules answer PRODUCT_ALREADY_PROVISIONED and the portal takes
     * the resubmit path.
     */
    private Optional<Order> findOrderInProgress(
        UUID businessPartnerId,
        ProductTypeDto productType,
        TrustOnboardingSubmissionDto submission
    ) {
        var openOrder = orderRepository
            .findOpenOrders(businessPartnerId, OrderMapper.toProductType(productType))
            .stream()
            .findFirst();
        // a set submittedAt means the submission was submitted at least once
        if (openOrder.isPresent() || submission == null || submission.submittedAt() != null) {
            return openOrder;
        }
        return orderRepository.findFirstByTrustOnboardingSubmissionIdAndStatusNot(submission.id(), OrderStatus.EXPIRED);
    }

    // Room for another slot means the limit for buying new slots, not the number of empty slots.
    private ProductOfferAvailabilityDto evaluateAdditionalDid(UUID businessPartnerId) {
        var count = identifierEntryService.getLimits(businessPartnerId).count();
        if (count.current() >= count.max()) {
            return notAvailable(ProductNotAvailabilityReasonDto.OBJECT_COUNT_LIMIT_REACHED);
        }
        return available();
    }

    private ProductOfferAvailabilityDto evaluateTrustRegistration(
        TrustOnboardingSubmissionDto submission,
        boolean submissionTimedOut
    ) {
        // already submitted once: a resubmission needs no order and goes through its own action
        if (submission.submittedAt() != null) {
            return notAvailable(ProductNotAvailabilityReasonDto.PRODUCT_ALREADY_PROVISIONED);
        }
        if (submission.status() != TrustOnboardingSubmissionStatusDto.UNSUBMITTED || submissionTimedOut) {
            return notAvailable(ProductNotAvailabilityReasonDto.SUBMISSION_NOT_SUBMITTABLE);
        }
        return available();
    }

    // The backend decides whether a fee applies, never the client.
    private ProductOfferPaymentRequirementDto evaluatePayment(
        UUID businessPartnerId,
        ProductTypeDto productType,
        TrustOnboardingSubmissionDto submission
    ) {
        if (businessPartnerService.isGovernmental(businessPartnerId)) {
            return notRequired(PaymentNotRequiredReasonDto.GOVERNMENTAL);
        }
        if (!Boolean.TRUE.equals(functionalityProperties.paymentEnabled())) {
            return notRequired(PaymentNotRequiredReasonDto.PAYMENT_DISABLED);
        }
        if (productType == ProductTypeDto.TRUST_REGISTRATION && submission.type().isRenewal()) {
            return notRequired(PaymentNotRequiredReasonDto.RENEWAL);
        }
        return new ProductOfferPaymentRequirementDto(true, null);
    }

    private static ProductOfferAvailabilityDto available() {
        return new ProductOfferAvailabilityDto(true, null, null);
    }

    private static ProductOfferAvailabilityDto notAvailable(ProductNotAvailabilityReasonDto reason) {
        return notAvailable(reason, null);
    }

    private static ProductOfferAvailabilityDto notAvailable(ProductNotAvailabilityReasonDto reason, UUID orderId) {
        return new ProductOfferAvailabilityDto(false, reason, orderId);
    }

    private static ProductOfferPaymentRequirementDto notRequired(PaymentNotRequiredReasonDto reason) {
        return new ProductOfferPaymentRequirementDto(false, reason);
    }
}
