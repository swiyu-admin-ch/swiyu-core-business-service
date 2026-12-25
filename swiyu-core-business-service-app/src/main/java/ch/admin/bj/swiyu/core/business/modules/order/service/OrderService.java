package ch.admin.bj.swiyu.core.business.modules.order.service;

import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.common.api.utils.PageableUtils;
import ch.admin.bj.swiyu.core.business.common.config.FunctionalityProperties;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessDataIntegrityViolationException;
import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceNotFoundException;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryService;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.order.api.OrderDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.OrderFilterDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.PlaceOrderRequestDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.ProductOfferDto;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderPredicates;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderRepository;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderStatus;
import ch.admin.bj.swiyu.core.business.modules.order.domain.QOrder;
import ch.admin.bj.swiyu.core.business.modules.order.domain.publisher.OrderEventPublisher;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.OrderNotSettleableException;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.ProductNotAvailableException;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.TrustSubmissionVersionConflictException;
import ch.admin.bj.swiyu.core.business.modules.payment.api.OrderPaymentInitiation;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentDto;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentStatusDto;
import ch.admin.bj.swiyu.core.business.modules.payment.exceptions.PaymentDisabledException;
import ch.admin.bj.swiyu.core.business.modules.payment.service.PaymentService;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmissionDto;
import ch.admin.bj.swiyu.core.business.modules.trust.exceptions.SubmissionNotSubmittableException;
import ch.admin.bj.swiyu.core.business.modules.trust.service.onboarding.TrustOnboardingService;
import com.querydsl.core.BooleanBuilder;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.LockAssert;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final ProductOfferEvaluator productOfferEvaluator;
    private final TrustOnboardingService trustOnboardingService;
    private final BusinessPartnerService businessPartnerService;
    private final IdentifierEntryService identifierEntryService;
    private final OrderEventPublisher orderEventPublisher;
    private final FunctionalityProperties functionalityProperties;
    private final PaymentService paymentService;
    private final PlatformTransactionManager transactionManager;

    @Transactional(readOnly = true)
    public ProductOfferDto getProductOffer(UUID businessPartnerId, ProductTypeDto productType, UUID submissionId) {
        // Only a trust registration has a submission whose state and type affect the offer.
        var submission = isTrustRegistration(productType) ? getTrustSubmission(businessPartnerId, submissionId) : null;
        return productOfferEvaluator.evaluate(businessPartnerId, productType, submission);
    }

    /**
     * Places the order of a product. The offer is evaluated again, so the client cannot order what it was not
     * offered. A free order is settled at once and announced with TiOrderSettledEvent; a chargeable one waits for its
     * payment (PAYMENT_REQUIRED).
     */
    @Transactional
    public OrderDto placeOrder(UUID businessPartnerId, PlaceOrderRequestDto request) {
        var productType = request.productType();
        var submission = isTrustRegistration(productType)
            ? getTrustSubmission(businessPartnerId, request.trustOnboardingSubmissionId())
            : null;
        if (submission != null && !submission.version().equals(request.trustOnboardingSubmissionVersion())) {
            throw new TrustSubmissionVersionConflictException(
                "Trust onboarding submission '%s' has version %s, but the order was placed for version %s".formatted(
                    submission.id(),
                    submission.version(),
                    request.trustOnboardingSubmissionVersion()
                )
            );
        }

        var offer = productOfferEvaluator.evaluate(businessPartnerId, productType, submission);
        if (!offer.availability().available()) {
            throw new ProductNotAvailableException(
                "Product %s cannot be ordered for business partner '%s': %s".formatted(
                    productType,
                    businessPartnerId,
                    offer.availability().notAvailableReason()
                )
            );
        }
        // A trust submission is sent after the payment, so the partner must not pay for an incomplete one.
        if (submission != null) {
            trustOnboardingService.validateCanBeSubmitted(submission.id());
        }

        var order = new Order(
            UUID.randomUUID(),
            businessPartnerId,
            OrderMapper.toProductType(productType),
            submission == null ? null : submission.id()
        );
        if (offer.payment().required()) {
            orderRepository.saveAndFlush(order);
        } else {
            settleOrderUnpaid(order, offer);
        }
        log.info(
            "Placed order '{}' for product {} of business partner '{}', status {}",
            order.getId(),
            productType,
            businessPartnerId,
            order.getStatus()
        );
        return OrderMapper.toOrderDto(order);
    }

    @Transactional(readOnly = true)
    public OrderDto getOrder(UUID businessPartnerId, UUID orderId) {
        return OrderMapper.toOrderDto(findOrderOfPartner(businessPartnerId, orderId));
    }

    /**
     * Starts or resumes the payment of the partner's order. Deliberately not transactional: the payment service calls
     * Saferpay and opens its own short transactions, so no database transaction stays open during that call.
     */
    public OrderPaymentInitiation initiateOrderPayment(UUID businessPartnerId, UUID orderId, URL returnUrl) {
        if (!Boolean.TRUE.equals(functionalityProperties.paymentEnabled())) {
            throw new PaymentDisabledException();
        }
        var order = findOrderOfPartner(businessPartnerId, orderId);
        if (order.getStatus() != OrderStatus.PAYMENT_REQUIRED) {
            throw new ProductNotAvailableException(
                "Order '%s' cannot be paid because its status is %s.".formatted(orderId, order.getStatus())
            );
        }
        // As when ordering: the partner must not pay for a submission that timed out or cannot be submitted.
        if (order.getTrustOnboardingSubmissionId() != null) {
            trustOnboardingService.validateCanBeSubmitted(order.getTrustOnboardingSubmissionId());
        }
        return paymentService.initiateOrderPayment(businessPartnerId, orderId, order.getProductType(), returnUrl);
    }

    @Transactional(readOnly = true)
    public Page<OrderDto> searchOrders(UUID businessPartnerId, OrderFilterDto filter, Pageable pageable) {
        var order = QOrder.order;
        var where = new BooleanBuilder(order.businessPartnerId.eq(businessPartnerId));
        if (filter.productTypes() != null) {
            where.and(order.productType.in(filter.productTypes().stream().map(OrderMapper::toProductType).toList()));
        }
        if (filter.statuses() != null) {
            where.and(order.status.in(filter.statuses().stream().map(OrderMapper::toOrderStatus).toList()));
        }
        if (filter.trustOnboardingSubmissionIds() != null) {
            where.and(order.trustOnboardingSubmissionId.in(filter.trustOnboardingSubmissionIds()));
        }
        if (filter.isOpenOnly()) {
            where.and(OrderPredicates.isOpen());
        }
        return orderRepository
            .findAll(where, PageableUtils.toDbPageableFromUserPageable(OrderDto.class, Order.class, pageable))
            .map(OrderMapper::toOrderDto);
    }

    /**
     * Carries out the effects of a settled order, once. Runs in the transaction of the provisioning consumer, so a
     * failed effect also leaves the order unprovisioned and the message can be sent again once the cause is fixed.
     *
     * The identifier service checks the DID limit again when creating an additional slot.
     *
     * @throws SubmissionNotSubmittableException if the trust submission can no longer be submitted
     */
    @Transactional
    public void provisionOrder(UUID orderId) {
        var order = orderRepository
            .findById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("No order found with id " + orderId));
        if (order.getStatus() != OrderStatus.SETTLED || order.getProvisionedAt() != null) {
            log.info("Order '{}' is not settled or already provisioned: nothing to provision", orderId);
            return;
        }
        // Flushed before the effects, so a concurrent run fails on the version check before provisioning anything.
        order.markAsProvisioned();
        orderRepository.saveAndFlush(order);
        var businessPartnerId = order.getBusinessPartnerId();
        switch (order.getProductType()) {
            case BASE_REGISTRATION -> provisionBaseRegistration(orderId, businessPartnerId);
            case ADDITIONAL_DID -> identifierEntryService.createIdentifierEntry(businessPartnerId);
            case TRUST_REGISTRATION -> trustOnboardingService.submitForSettledOrder(
                order.getTrustOnboardingSubmissionId()
            );
        }
        log.info(
            "Provisioned order '{}' for product {} of business partner '{}'",
            orderId,
            order.getProductType(),
            businessPartnerId
        );
    }

    /** Settles the order of a confirmed payment and announces it in the same transaction. */
    @Transactional
    public void settleOrderPaid(UUID paymentId) {
        // 1. The payment must exist and have succeeded.
        var payment = getPaymentForSettlement(paymentId);
        if (payment.status() != PaymentStatusDto.SUCCEEDED) {
            throw new OrderNotSettleableException("Payment '%s' has not succeeded.".formatted(paymentId));
        }

        // 2. Its order must exist, belong to the same partner and product, and still wait for payment.
        var order = orderRepository
            .findById(payment.orderId())
            .orElseThrow(() ->
                new OrderNotSettleableException(
                    "Payment '%s' references unknown order '%s'.".formatted(paymentId, payment.orderId())
                )
            );
        if (!order.getBusinessPartnerId().equals(payment.businessPartnerId())) {
            throw new OrderNotSettleableException(
                "Payment '%s' does not match the business partner of order '%s'.".formatted(paymentId, order.getId())
            );
        }
        if (OrderMapper.toProductType(payment.product()) != order.getProductType()) {
            throw new OrderNotSettleableException(
                "Payment '%s' does not match the product of order '%s'.".formatted(paymentId, order.getId())
            );
        }
        if (order.getStatus() != OrderStatus.PAYMENT_REQUIRED) {
            throw new OrderNotSettleableException(
                "Payment '%s' cannot settle order '%s' in status %s.".formatted(
                    paymentId,
                    order.getId(),
                    order.getStatus()
                )
            );
        }
        if (order.getTrustOnboardingSubmissionId() != null) {
            validateTrustOrderCanBeSettled(paymentId, order);
        }

        // 3. Settle and announce; flushed first, so a concurrent settlement fails on the version check.
        order.settlePaid();
        orderRepository.saveAndFlush(order);
        orderEventPublisher.publishOrderSettledEvent(order.getId());
        log.info("Payment '{}' settled order '{}'", paymentId, order.getId());
    }

    /**
     * Expires the unpaid trust registration orders of the given timed-out submissions, so a late payment is not
     * delivered. Paid orders and additional DID orders never expire. Each order is expired in its own transaction, so
     * one failing order does not hold back the others; the version check makes a payment settled at the same time win
     * or fail cleanly. An order that failed to expire stays unpaid, and its payment and settlement are still refused
     * because its submission timed out.
     *
     * @return the number of expired orders
     */
    public int expireOrdersBySubmissionIds(Collection<UUID> timedOutSubmissionIds) {
        // To assert that the lock is held (prevents misconfiguration errors)
        LockAssert.assertLocked();

        if (timedOutSubmissionIds.isEmpty()) {
            return 0;
        }
        var order = QOrder.order;
        var orderIds = new ArrayList<UUID>();
        orderRepository
            .findAll(
                order.status
                    .eq(OrderStatus.PAYMENT_REQUIRED)
                    .and(order.productType.eq(ProductType.TRUST_REGISTRATION))
                    .and(order.trustOnboardingSubmissionId.in(timedOutSubmissionIds))
            )
            .forEach(expiring -> orderIds.add(expiring.getId()));

        var transactionTemplate = new TransactionTemplate(transactionManager);
        var expired = 0;
        for (var orderId : orderIds) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> expireUnpaidOrder(orderId)))) {
                    expired++;
                }
            } catch (RuntimeException e) {
                log.error("Order '{}' could not be expired with its timed-out trust submission", orderId, e);
            }
        }
        log.info("{} orders expired with their timed-out trust submission.", expired);
        return expired;
    }

    /** Whether the partner has a settled order, paid or free. Such a partner is never removed as abandoned. */
    @Transactional(readOnly = true)
    public boolean hasSettledOrder(UUID businessPartnerId) {
        return orderRepository.existsByBusinessPartnerIdAndStatus(businessPartnerId, OrderStatus.SETTLED);
    }

    @Transactional
    public void hardDeleteByPartnerId(UUID businessPartnerId) {
        log.info("Hard deleting all orders of business partner '{}'", businessPartnerId);
        orderRepository.deleteByBusinessPartnerId(businessPartnerId);
    }

    private Order findOrderOfPartner(UUID businessPartnerId, UUID orderId) {
        return orderRepository
            .findById(orderId)
            .filter(order -> order.getBusinessPartnerId().equals(businessPartnerId))
            .orElseThrow(() -> new ResourceNotFoundException("No order found with id " + orderId));
    }

    /** Expires the order if it still waits for its payment; read again, as it may have been paid in the meantime. */
    private boolean expireUnpaidOrder(UUID orderId) {
        var order = orderRepository.findById(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.PAYMENT_REQUIRED) {
            return false;
        }
        order.markAsExpired();
        orderRepository.saveAndFlush(order);
        return true;
    }

    private PaymentDto getPaymentForSettlement(UUID paymentId) {
        try {
            return paymentService.getPayment(paymentId);
        } catch (ResourceNotFoundException e) {
            throw new OrderNotSettleableException("Payment '%s' does not exist.".formatted(paymentId), e);
        }
    }

    private void validateTrustOrderCanBeSettled(UUID paymentId, Order order) {
        // The timeout job sets this status, as for the product offer and the payment initiation.
        // A missing submission is a technical error and propagates as such.
        if (trustOnboardingService.getTrustOnboardingSubmission(order.getTrustOnboardingSubmissionId()).timedOut()) {
            throw new OrderNotSettleableException(
                "Payment '%s' cannot settle order '%s' for a timed-out trust submission.".formatted(
                    paymentId,
                    order.getId()
                )
            );
        }
    }

    /** Settles a free order and announces it, in the same transaction, so its provisioning can start. */
    private void settleOrderUnpaid(Order order, ProductOfferDto offer) {
        order.settleUnpaid(OrderMapper.toPaymentNotRequiredReason(offer.payment().notRequiredReason()));
        orderRepository.saveAndFlush(order);
        orderEventPublisher.publishOrderSettledEvent(order.getId());
    }

    /** Activates the partner with its first DID slot. An already active partner here is a bug, not a business case. */
    private void provisionBaseRegistration(UUID orderId, UUID businessPartnerId) {
        if (businessPartnerService.isProvisioned(businessPartnerId)) {
            throw new IllegalStateException(
                "Base registration order '%s' cannot be provisioned because business partner '%s' is already active.".formatted(
                    orderId,
                    businessPartnerId
                )
            );
        }
        businessPartnerService.provision(businessPartnerId);
        identifierEntryService.createIdentifierEntry(businessPartnerId);
    }

    private static boolean isTrustRegistration(ProductTypeDto productType) {
        return productType == ProductTypeDto.TRUST_REGISTRATION;
    }

    /** The trust submission a TRUST_REGISTRATION order is about. It must belong to the partner. */
    private TrustOnboardingSubmissionDto getTrustSubmission(UUID businessPartnerId, UUID submissionId) {
        if (submissionId == null) {
            throw new BusinessDataIntegrityViolationException(
                "trustOnboardingSubmissionId is required for product TRUST_REGISTRATION"
            );
        }
        var submission = trustOnboardingService.getTrustOnboardingSubmission(submissionId);
        if (!submission.partnerId().equals(businessPartnerId)) {
            // do not reveal that a submission of another partner exists
            throw new ResourceNotFoundException("No trust onboarding submission found with id " + submissionId);
        }
        return submission;
    }
}
