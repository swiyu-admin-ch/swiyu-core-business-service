package ch.admin.bj.swiyu.core.business.modules.payment.service;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bj.swiyu.core.business.common.api.utils.PageableUtils;
import ch.admin.bj.swiyu.core.business.common.audit.AuditMapper;
import ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher;
import ch.admin.bj.swiyu.core.business.common.audit.PaymentAuditDto;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessExceptionErrorCode;
import ch.admin.bj.swiyu.core.business.common.exceptions.ExternalSystemException;
import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceNotFoundException;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.SaferpayClient;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertResult.SaferpayTransaction;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCancelCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCaptureCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayCaptureResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayInitializePaymentCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayInitializeResult;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayTransactionStatus;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentDto;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentFilterDto;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentInitializationRequestDto;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentInitializationResponseDto;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Amount;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Payment;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentProductCatalog;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentReferenceIdGenerator;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentRepository;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentReturnUrlValidator;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentStatus;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.QPayment;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.event.TiPaymentChangeNotificationReceivedEventBuilder;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.event.TiPaymentSucceededEventBuilder;
import ch.admin.bj.swiyu.core.business.modules.payment.exceptions.PaymentFinalizationFailedException;
import ch.admin.bj.swiyu.core.business.modules.payment.exceptions.PaymentInitializationFailedException;
import ch.admin.bj.swiyu.messagetype.ti.TiPaymentChangeNotificationReceivedEvent;
import ch.admin.bj.swiyu.messagetype.ti.TiPaymentSucceededEvent;
import ch.admin.bj.swiyu.messagetype.ti.common.BeanReferenceMessageKey;
import com.querydsl.core.BooleanBuilder;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.LockAssert;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

@Service
@Slf4j
public class PaymentService {

    /** Partial unique index of the payment table: at most one PENDING payment per business partner and product. */
    private static final String PENDING_PAYMENT_UNIQUE_INDEX = "payment_business_partner_id_product_pending_key";

    private final PaymentRepository paymentRepository;
    private final PaymentReturnUrlValidator paymentReturnUrlValidator;
    private final PaymentProductCatalog paymentProductCatalog;
    private final BusinessPartnerService businessPartnerService;
    private final SaferpayClient saferpayClient;
    private final TransactionalOutbox transactionalOutbox;

    /** Short standalone transactions for payment initialization outside a surrounding transaction. */
    private final TransactionTemplate transactionTemplate;

    /**
     * Commits writes that must survive the surrounding idempotent-consumer transaction, e.g. the FAILED
     * state before finalizePayment throws.
     */
    private final TransactionTemplate transactionTemplateRequiresNew;

    private final EntityManager entityManager;
    private final AuditPublisher auditPublisher;

    @Autowired
    public PaymentService(
        PaymentRepository paymentRepository,
        PaymentReturnUrlValidator paymentReturnUrlValidator,
        PaymentProductCatalog paymentProductCatalog,
        BusinessPartnerService businessPartnerService,
        SaferpayClient saferpayClient,
        TransactionalOutbox transactionalOutbox,
        TransactionTemplate transactionTemplate,
        @Autowired(required = false) @Qualifier(
            "transactionTemplateRequiresNew"
        ) TransactionTemplate transactionTemplateRequiresNew,
        EntityManager entityManager,
        AuditPublisher auditPublisher
    ) {
        this.paymentRepository = paymentRepository;
        this.paymentReturnUrlValidator = paymentReturnUrlValidator;
        this.paymentProductCatalog = paymentProductCatalog;
        this.businessPartnerService = businessPartnerService;
        this.saferpayClient = saferpayClient;
        this.transactionalOutbox = transactionalOutbox;
        this.transactionTemplate = transactionTemplate;
        this.transactionTemplateRequiresNew = transactionTemplateRequiresNew;
        this.entityManager = entityManager;
        this.auditPublisher = auditPublisher;
    }

    /**
     * Initiates a payment for the requested product at its current catalog price, see startPayment.
     */
    public PaymentInitializationResponseDto initiatePayment(PaymentInitializationRequestDto request) {
        // the returnUrl is supplied by the caller - only accept it if it points to one of our own frontends
        paymentReturnUrlValidator.validate(request.returnUrl());
        businessPartnerService.validateBusinessPartnerExists(request.businessPartnerId());

        var product = PaymentMapper.toProductType(request.product());
        return startPayment(
            request.businessPartnerId(),
            request.orderId(),
            product,
            Amount.chf(paymentProductCatalog.priceFor(product)),
            request.returnUrl().toString()
        );
    }

    @Transactional(readOnly = true)
    public PaymentDto getPayment(UUID paymentId) {
        return PaymentMapper.toPaymentDto(findPayment(paymentId));
    }

    @Transactional(readOnly = true)
    public Page<PaymentDto> getPayments(PaymentFilterDto filter, Pageable pageable) {
        var payment = QPayment.payment;
        var where = new BooleanBuilder();
        if (filter.businessPartnerIds() != null) {
            where.and(payment.businessPartnerId.in(filter.businessPartnerIds()));
        }
        if (filter.orderIds() != null) {
            where.and(payment.orderId.in(filter.orderIds()));
        }
        if (filter.productTypes() != null) {
            where.and(payment.product.in(filter.productTypes().stream().map(PaymentMapper::toProductType).toList()));
        }
        if (filter.statuses() != null) {
            where.and(payment.status.in(filter.statuses().stream().map(PaymentMapper::toPaymentStatus).toList()));
        }
        return paymentRepository
            .findAll(
                where,
                PageableUtils.toDbPageableFromUserPageable(
                    PaymentDto.class,
                    Payment.class,
                    pageable,
                    Map.of("amount", "amount.value")
                )
            )
            .map(PaymentMapper::toPaymentDto);
    }

    /**
     * Deletes all payments of the business partner. They reference the orders of the partner, so they
     * have to be deleted before the orders.
     */
    @Transactional
    public void hardDeleteByPartnerId(UUID businessPartnerId) {
        log.info("Hard deleting all payments of business partner '{}'", businessPartnerId);
        paymentRepository.deleteByBusinessPartnerId(businessPartnerId);
    }

    /**
     * Without a payment page the PENDING payment can never be paid, and as long as it stays PENDING it
     * blocks every further payment for the same business partner and product. Therefore it is marked
     * FAILED when Saferpay cannot be reached or rejects the request.
     */
    private SaferpayInitializeResult initializeSaferpayPayment(
        UUID paymentId,
        SaferpayInitializePaymentCommand command
    ) {
        try {
            return saferpayClient.initialize(command);
        } catch (RuntimeException e) {
            transactionTemplate.execute(status -> markAsFailed(paymentId));
            throw e;
        }
    }

    /**
     * Saves the PENDING payment in its own transaction.
     *
     * Special case double click: two requests (A and B) arrive at the same time.
     * 1. Both pass the "is there already a pending payment?" check, because neither has saved anything yet.
     * 2. Both try to insert their payment. The database lets A in first and makes B wait, because only
     *    one PENDING payment per business partner and product is allowed (unique index).
     * 3. As soon as A is committed, the database rejects B's insert with an error naming that index.
     * 4. We recognize the index name and answer B with the same error as the check itself (HTTP 400,
     *    payment already pending) instead of a technical error (HTTP 500).
     *
     * So the unique index is the real guarantee; the check in the code only gives the normal case (first
     * payment already saved) a clean error without relying on a database exception.
     */
    private Payment createPendingPaymentInTransaction(
        UUID businessPartnerId,
        UUID orderId,
        ProductType product,
        Amount amount,
        String baseReturnUrl
    ) {
        try {
            return transactionTemplate.execute(status ->
                createPendingPayment(businessPartnerId, orderId, product, amount, baseReturnUrl)
            );
        } catch (DataIntegrityViolationException e) {
            if (isPendingPaymentIndexViolation(e)) {
                throw alreadyPending(businessPartnerId, product);
            }
            // Anything else is unexpected, e.g. the (very unlikely) collision of the random referenceId.
            throw e;
        }
    }

    private static boolean isPendingPaymentIndexViolation(DataIntegrityViolationException e) {
        var message = e.getMostSpecificCause().getMessage();
        return message != null && message.contains(PENDING_PAYMENT_UNIQUE_INDEX);
    }

    private static PaymentInitializationFailedException alreadyPending(UUID businessPartnerId, ProductType product) {
        return new PaymentInitializationFailedException(
            BusinessExceptionErrorCode.PAYMENT_ALREADY_PENDING,
            "A pending payment for product '%s' already exists for business partner '%s'.".formatted(
                PaymentMapper.toProductTypeDto(product),
                businessPartnerId
            )
        );
    }

    private Payment createPendingPayment(
        UUID businessPartnerId,
        UUID orderId,
        ProductType product,
        Amount amount,
        String baseReturnUrl
    ) {
        if (
            paymentRepository.existsByBusinessPartnerIdAndProductAndStatus(
                businessPartnerId,
                product,
                PaymentStatus.PENDING
            )
        ) {
            throw alreadyPending(businessPartnerId, product);
        }
        var paymentId = UUID.randomUUID();
        var payment = new Payment(
            paymentId,
            businessPartnerId,
            orderId,
            PaymentReferenceIdGenerator.generate(),
            product,
            amount,
            appendPaymentIdPathSegment(baseReturnUrl, paymentId)
        );
        return paymentRepository.saveAndFlush(payment);
    }

    /**
     * Starts a new payment in three steps.
     * 1. Save the payment in our database with status PENDING, and finish (commit) that database work.
     *    The stored returnUrl is the given baseReturnUrl with the paymentId appended as path segment.
     * 2. Then call Saferpay to open the payment page for it. The browser comes back to that returnUrl.
     * 3. Finally store Saferpay's answer (token, redirect URL, expiration) on the payment, in a second
     *    short transaction.
     *
     * Saferpay is called with no database transaction open on purpose: a slow or hanging Saferpay must
     * not keep a database connection occupied.
     */
    private PaymentInitializationResponseDto startPayment(
        UUID businessPartnerId,
        UUID orderId,
        ProductType product,
        Amount amount,
        String baseReturnUrl
    ) {
        var pending = createPendingPaymentInTransaction(businessPartnerId, orderId, product, amount, baseReturnUrl);

        var result = initializeSaferpayPayment(
            pending.getId(),
            new SaferpayInitializePaymentCommand(
                pending.getReferenceId(),
                pending.getAmount().getValue(),
                pending.getAmount().getCurrency(),
                paymentProductCatalog.descriptionFor(pending.getProduct()),
                pending.getReturnUrl()
            )
        );

        var updated = transactionTemplate.execute(status -> applySaferpayResult(pending.getId(), result));
        return PaymentMapper.toResponseDto(updated);
    }

    private Payment applySaferpayResult(UUID paymentId, SaferpayInitializeResult result) {
        var payment = findPayment(paymentId);
        payment.applySaferpayInitialization(result.token(), result.expiration(), result.redirectUrl());
        return payment;
    }

    private Payment markAsFailed(UUID paymentId) {
        var payment = findPayment(paymentId);
        payment.markAsFailed();
        return payment;
    }

    /**
     * Persists the Saferpay transaction ID in a separate transaction (crash-safety).
     * This ensures the transaction ID is saved even if subsequent capture fails.
     */
    private void persistTransactionIdInNewTransaction(UUID paymentId, String transactionId) {
        transactionTemplateRequiresNew.executeWithoutResult(_ ->
            findPayment(paymentId).setSaferpayTransactionId(transactionId)
        );
    }

    private Payment findPayment(UUID paymentId) {
        return paymentRepository.findById(paymentId).orElseThrow(() -> paymentNotFound(paymentId));
    }

    private static ResourceNotFoundException paymentNotFound(UUID paymentId) {
        return new ResourceNotFoundException("No payment found with id " + paymentId);
    }

    /**
     * Builds the URL the browser is sent to after the payment: the caller's returnUrl with the paymentId
     * as last path segment, e.g. ".../payment" becomes ".../payment/{paymentId}". This matches the
     * frontend route pattern "payment/:paymentId".
     */
    private static String appendPaymentIdPathSegment(String returnUrl, UUID paymentId) {
        return UriComponentsBuilder.fromUriString(returnUrl).pathSegment(paymentId.toString()).build().toUriString();
    }

    /**
     * Handles a payment notification from Saferpay (B2B callback).
     * Publishes a TiPaymentChangeNotificationReceivedEvent if the payment exists.
     * Returns 200 even if payment is not found (idempotency - Saferpay may retry).
     *
     * @param referenceId the payment referenceId from Saferpay
     */
    @Transactional // the transactional outbox only publishes within a transaction
    public void handleSaferpayCallback(String referenceId) {
        Optional<Payment> paymentOpt = paymentRepository.findByReferenceId(referenceId);
        if (paymentOpt.isEmpty()) {
            // Return 200 even if not found (idempotency - Saferpay may retry)
            return;
        }
        publishChangeNotification(paymentOpt.get().getId());
    }

    /**
     * Safety net for payments whose Saferpay webhook never arrived: publishes the same change notification
     * as the webhook for each PENDING payment whose Saferpay session expired, so finalizePayment runs.
     *
     * We wait for the session to expire because while the user is still paying, finalizePayment would mark
     * the payment as FAILED.
     *
     * <p>Paged so the ids are not all loaded at once. The payments stay PENDING until this transaction
     * commits (the outbox publishes afterwards), so the pages do not shift while we walk them.
     *
     * @return the number of notifications published
     */
    @Transactional
    public int reconcilePendingPayments(Duration gracePeriod, Duration lookback, int batchSize) {
        // only one pod may run this
        LockAssert.assertLocked();

        var now = Instant.now();
        var cutoff = now.minus(gracePeriod);
        var createdAfter = now.minus(lookback);
        var published = 0;
        Slice<UUID> page;
        Pageable pageable = PageRequest.of(0, batchSize);
        do {
            page = paymentRepository.findPendingPaymentIdsToReconcile(cutoff, createdAfter, pageable);
            for (var paymentId : page) {
                log.info(
                    "Payment {} is still PENDING after its Saferpay session expired, publishing a change notification",
                    paymentId
                );
                publishChangeNotification(paymentId);
                published++;
            }
            pageable = page.nextPageable();
        } while (page.hasNext());
        return published;
    }

    /** Triggers finalizePayment via Kafka. Used by the webhook and the reconciliation job. */
    private void publishChangeNotification(UUID paymentId) {
        var event = TiPaymentChangeNotificationReceivedEventBuilder.create().paymentId(paymentId).build();
        var topic = TiPaymentChangeNotificationReceivedEvent.TypeRef.DEFAULT_TOPIC;

        transactionalOutbox.sendMessage(event, messageKey(topic, paymentId), topic);
    }

    /** Kafka message key per payment. Must be an Avro record, a plain string cannot be serialized. */
    private static BeanReferenceMessageKey messageKey(String topic, UUID paymentId) {
        return BeanReferenceMessageKey.newBuilder()
            .setNamespace(TiPaymentChangeNotificationReceivedEvent.TypeRef.SYSTEM_NAME)
            .setName(topic)
            .setId(paymentId.toString())
            .build();
    }

    /**
     * Finalizes a payment after receiving a notification from Saferpay.
     * This method is called by PaymentChangeNotificationEventProcessor.
     * It calls Saferpay Assert and, for an AUTHORIZED transaction, Capture. An already CAPTURED
     * transaction skips Capture, while a PENDING transaction is left PENDING for the next trigger.
     *
     * @param paymentId the payment to finalize
     */
    @Transactional
    public void finalizePayment(UUID paymentId) {
        var payment = findPayment(paymentId);
        if (skipFinalizationIfCompleted(payment)) {
            return;
        }

        var assertion = assertPayment(payment);
        if (assertion.isEmpty()) {
            // never completed by the payer: assertPayment has already marked the payment as FAILED
            return;
        }
        var assertResult = assertion.get();
        var transaction = assertResult.transaction();

        // Persist the transaction id before Capture, so it survives a later failure.
        persistTransactionIdInNewTransaction(payment.getId(), transaction.transactionId());
        entityManager.refresh(payment);

        if (transaction.isPending()) {
            log.info("Payment {} is still PENDING after Assert, leaving it PENDING for the next trigger", paymentId);
            return;
        }

        if (transaction.isCaptured()) {
            // Saferpay already captured this transaction (immediate capture, or a redelivery after our
            // local transaction rolled back). It is paid, so skip Capture but still complete the payment.
            log.info("Payment {} is already CAPTURED after Assert, skipping Capture", paymentId);
            failCapturedPaymentIfWrongAmount(payment, transaction);
            completePayment(payment, assertResult);
            return;
        }

        if (!transaction.isAuthorized()) {
            log.warn("Payment {} has status '{}' after Assert, marking as FAILED", paymentId, transaction.status());
            payment.markAsFailed();
            return;
        }

        cancelAuthorizedPaymentIfWrongAmount(payment, transaction);
        cancelPaymentIfLiabilityShiftMissing(paymentId, assertResult);
        captureTransaction(paymentId, transaction.transactionId());
        completePayment(payment, assertResult);
    }

    /** Returns true for payments that must not be finalized again. */
    private boolean skipFinalizationIfCompleted(Payment payment) {
        if (payment.getStatus() == PaymentStatus.SUCCEEDED) {
            log.info("Payment {} already SUCCEEDED, skipping finalization", payment.getId());
            return true;
        }
        if (payment.getStatus() == PaymentStatus.FAILED) {
            log.info("Payment {} is in terminal state {}, skipping finalization", payment.getId(), payment.getStatus());
            return true;
        }
        return false;
    }

    /**
     * Calls Saferpay Assert and returns its result. Every failure marks the payment as FAILED here:
     * <ul>
     *   <li>never completed by the payer (no token, or a 4xx other than 401/403): marked in the current
     *   transaction, returns empty, nobody has to act;</li>
     *   <li>any other failure: marked in a new transaction, so it survives the rollback, then throws.</li>
     * </ul>
     */
    private Optional<SaferpayAssertResult> assertPayment(Payment payment) {
        var paymentId = payment.getId();
        var token = payment.getSaferpayToken();
        if (token == null) {
            // The Saferpay payment page was never opened, so there is nothing to finalize and nobody has to act
            log.warn("Payment {} has no Saferpay token, marking it as FAILED", paymentId);
            payment.markAsFailed();
            return Optional.empty();
        }

        SaferpayAssertResult assertResult;
        try {
            assertResult = saferpayClient.assertPayment(new SaferpayAssertCommand(token));
        } catch (RuntimeException e) {
            if (isPaymentNotCompleted(e)) {
                // e.g. the payer abandoned or cancelled the payment page: expected, nobody has to act
                log.warn("Saferpay Assert reports payment {} as not completed, marking it as FAILED", paymentId, e);
                payment.markAsFailed();
                return Optional.empty();
            }
            log.error("Saferpay Assert failed for payment {}", paymentId, e);
            markFailedInNewTransaction(paymentId);
            throw new PaymentFinalizationFailedException("Saferpay Assert failed for payment " + paymentId, e);
        }

        if (assertResult == null || assertResult.transaction() == null) {
            log.error("Saferpay Assert returned no transaction for payment {}", paymentId);
            markFailedInNewTransaction(paymentId);
            throw new PaymentFinalizationFailedException(
                "Saferpay Assert returned no transaction for payment " + paymentId
            );
        }
        return Optional.of(assertResult);
    }

    /** Captures an AUTHORIZED transaction and verifies that Saferpay reports it as CAPTURED. */
    private void captureTransaction(UUID paymentId, String transactionId) {
        SaferpayCaptureResult captureResult;
        try {
            captureResult = saferpayClient.captureTransaction(new SaferpayCaptureCommand(transactionId));
        } catch (RuntimeException e) {
            log.error("Saferpay Capture failed for payment {}", paymentId, e);
            // Do not mark as FAILED here - capture can be retried
            throw new PaymentFinalizationFailedException("Saferpay Capture failed for payment " + paymentId, e);
        }

        var captureStatus = captureResult.status();
        if (!SaferpayTransactionStatus.CAPTURED.equals(captureStatus)) {
            log.error("Payment {} capture status is '{}', expected CAPTURED", paymentId, captureStatus);
            throw new PaymentFinalizationFailedException(
                "Payment " + paymentId + " capture status is " + captureStatus + ", expected CAPTURED"
            );
        }
    }

    /** Marks a paid transaction as SUCCEEDED and publishes the success event and audit record. */
    private void completePayment(Payment payment, SaferpayAssertResult assertResult) {
        payment.markAsSucceeded(
            assertResult.getTransactionId(),
            Instant.now(),
            assertResult.getPaymentMethod(),
            assertResult.getCardHolderName(),
            assertResult.hasLiabilityShift()
        );

        transactionalOutbox.sendMessage(
            TiPaymentSucceededEventBuilder.create()
                .idempotenceId(payment.getId().toString())
                .paymentId(payment.getId())
                .build(),
            messageKey(TiPaymentSucceededEvent.TypeRef.DEFAULT_TOPIC, payment.getId()),
            TiPaymentSucceededEvent.TypeRef.DEFAULT_TOPIC
        );
        auditPublisher.paymentSucceeded(
            new PaymentAuditDto(
                payment.getId(),
                payment.getVersion(),
                payment.getBusinessPartnerId(),
                AuditMapper.toAuditJson(payment)
            )
        );

        log.info(
            "Payment {} finalized successfully with transactionId {}",
            payment.getId(),
            assertResult.getTransactionId()
        );
    }

    /** Persists FAILED in its own transaction so it survives a rollback of the surrounding transaction. */
    private void markFailedInNewTransaction(UUID paymentId) {
        transactionTemplateRequiresNew.executeWithoutResult(_ -> markAsFailed(paymentId));
    }

    /**
     * Saferpay answers Assert with a client error (4xx) when the transaction failed, e.g. the payer cancelled or
     * never finished the payment page. 401 and 403 are configuration problems and, like 5xx and an unreachable
     * Saferpay, stay errors.
     */
    private static boolean isPaymentNotCompleted(RuntimeException e) {
        if (!(e instanceof ExternalSystemException external) || external.getHttpStatusCode() == null) {
            return false;
        }
        var status = external.getHttpStatusCode();
        return (
            status.is4xxClientError() &&
            status.value() != HttpStatus.UNAUTHORIZED.value() &&
            status.value() != HttpStatus.FORBIDDEN.value()
        );
    }

    /**
     * Validates that the amount and currency from Saferpay Assert match the expected payment amount.
     * On a mismatch, an AUTHORIZED transaction is cancelled to release the authorization before the
     * payment is marked FAILED.
     *
     * @param payment the payment being finalized
     * @param transaction the transaction from Saferpay Assert
     */
    private void cancelAuthorizedPaymentIfWrongAmount(Payment payment, SaferpayTransaction transaction) {
        wrongAmountReason(payment, transaction).ifPresent(reason ->
            cancelSaferpayTransactionAndMarkPaymentFailed(payment.getId(), transaction.transactionId(), reason)
        );
    }

    /**
     * Validates amount and currency for an already CAPTURED transaction. On a mismatch the payment is
     * marked FAILED, but the transaction is not cancelled because the money already moved.
     *
     * @param payment the payment being finalized
     * @param transaction the transaction from Saferpay Assert
     */
    private void failCapturedPaymentIfWrongAmount(Payment payment, SaferpayTransaction transaction) {
        wrongAmountReason(payment, transaction).ifPresent(reason -> {
            log.warn(
                "Payment {}: {}, discovered a captured payment with wrong amount. Marking it as failed",
                payment.getId(),
                reason
            );
            markFailedInNewTransaction(payment.getId());
            throw new PaymentFinalizationFailedException("Payment " + payment.getId() + ": " + reason);
        });
    }

    private Optional<String> wrongAmountReason(Payment payment, SaferpayTransaction transaction) {
        var expectedAmount = payment.getAmount();
        var actualAmount = transaction.amount();
        var actualCurrencyCode = transaction.currencyCode();

        if (actualAmount == null || actualCurrencyCode == null) {
            return Optional.of("Saferpay transaction missing amount or currency");
        }

        // Compare amounts (Saferpay uses minor units, e.g. 15000 = 150.00 CHF)
        if (expectedAmount.getValue() != actualAmount.value()) {
            return Optional.of(
                "Amount mismatch: expected " + expectedAmount.getValue() + ", got " + actualAmount.value()
            );
        }

        // Compare currency codes
        if (!expectedAmount.getCurrency().equalsIgnoreCase(actualCurrencyCode)) {
            return Optional.of(
                "Currency mismatch: expected " + expectedAmount.getCurrency() + ", got " + actualCurrencyCode
            );
        }

        log.debug("Payment {}: Amount and currency validation passed", payment.getId());
        return Optional.empty();
    }

    /**
     * Cancels an AUTHORIZED Saferpay transaction and marks the payment FAILED.
     */
    private void cancelSaferpayTransactionAndMarkPaymentFailed(UUID paymentId, String transactionId, String reason) {
        log.warn("Payment {}: {}, cancelling Saferpay transaction {}", paymentId, reason, transactionId);
        cancelSaferpayTransaction(paymentId, transactionId);
        markFailedInNewTransaction(paymentId);
        throw new PaymentFinalizationFailedException("Payment " + paymentId + ": " + reason);
    }

    private void cancelSaferpayTransaction(UUID paymentId, String transactionId) {
        try {
            saferpayClient.cancelTransaction(new SaferpayCancelCommand(transactionId));
            log.info("Payment {}: Saferpay transaction {} cancelled successfully", paymentId, transactionId);
        } catch (RuntimeException e) {
            log.error("Payment {}: Failed to cancel Saferpay transaction {}", paymentId, transactionId, e);
            // Continue to mark as FAILED even if cancel fails
        }
    }

    /**
     * Validates liability shift from Saferpay Assert. Liability shift only applies to 3DS-capable
     * payment methods; for other methods it is ignored. On a 3DS method, a missing liability shift
     * cancels the authorization, marks the payment FAILED and stops.
     *
     * @param paymentId the payment being finalized
     * @param assertResult the result from Saferpay Assert
     */
    private void cancelPaymentIfLiabilityShiftMissing(UUID paymentId, SaferpayAssertResult assertResult) {
        if (!requires3DS(assertResult.getPaymentMethod())) {
            log.debug("Liability shift is not applicable for payment method {}", assertResult.getPaymentMethod());
            return;
        }

        if (assertResult.hasLiabilityShift()) {
            log.debug("liability shift is present for payment {}", paymentId);
            return;
        }

        cancelSaferpayTransactionAndMarkPaymentFailed(
            paymentId,
            assertResult.getTransactionId(),
            "Liability shift not achieved (3D-Secure authentication failed or not performed)"
        );
    }

    /**
     * Determines if a payment method requires 3DS (card-based payments).
     * Card payments like VISA, MASTERCARD, AMEX, MAESTRO require 3DS.
     *
     * @param paymentMethod the payment method from Saferpay
     * @return true if 3DS is required
     */
    private boolean requires3DS(String paymentMethod) {
        if (paymentMethod == null) {
            return false;
        }
        var method = paymentMethod.toUpperCase();
        return (
            "VISA".equals(method) ||
            "MASTERCARD".equals(method) ||
            "AMEX".equals(method) ||
            "AMERICAN EXPRESS".equals(method) ||
            "MAESTRO".equals(method) ||
            method.equals("POSTFINANCE") || // PostFinance Card
            "DINERS".equals(method) ||
            "DISCOVER".equals(method) ||
            "JCB".equals(method) ||
            "UNIONPAY".equals(method)
        );
    }
}
