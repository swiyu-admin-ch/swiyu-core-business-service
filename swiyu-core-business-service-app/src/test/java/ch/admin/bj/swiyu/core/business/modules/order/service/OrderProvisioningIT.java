package ch.admin.bj.swiyu.core.business.modules.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceNotFoundException;
import ch.admin.bj.swiyu.core.business.modules.documents.domain.PartnerDocumentType;
import ch.admin.bj.swiyu.core.business.modules.identifier.exceptions.DidLimitExceededException;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.order.domain.event.TiOrderSettledEventBuilder;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmitRequestDto;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.ProofOfPossession;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmission;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionStatus;
import ch.admin.bj.swiyu.core.business.modules.trust.exceptions.SubmissionNotSubmittableException;
import ch.admin.bj.swiyu.core.business.modules.trust.service.onboarding.TrustOnboardingService;
import ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData;
import ch.admin.bj.swiyu.core.business.test.PartnerDocumentTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.TrustOnboardingSubmissionTestData;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.messagetype.ti.TiBusinessPartnerUpdatedEvent;
import ch.admin.bj.swiyu.messagetype.ti.TiOrderSettledEvent;
import ch.admin.bj.swiyu.messagetype.ti.TiSendEmailCommand;
import ch.admin.bj.swiyu.messagetype.ti.TiTrustOnboardingSubmissionAcceptedEvent;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Provisioning of settled orders against a real database. The DID limit is lowered to two, so a partner reaches it
 * with its second slot.
 */
@ActiveProfiles("test")
@SpringBootTest(properties = "app.limits.identifier.default-max-count=2")
@WithAllTestContainerInitializers
@WithJeapAuthenticationToken
class OrderProvisioningIT {

    @Autowired
    OrderService orderService;

    @Autowired
    OrderSettledEventProcessor processor;

    @Autowired
    TestRepositories repos;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    TransactionalOutbox transactionalOutbox;

    @Autowired
    TrustOnboardingService trustOnboardingService;

    private UUID partnerId;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
        partnerId = UUID.randomUUID();
    }

    @Test
    void baseRegistration_provisionsThePartnerWithOneDidSlot() {
        saveInactivePartner();
        var order = saveSettledOrder(ProductType.BASE_REGISTRATION, null);

        orderService.provisionOrder(order.getId());

        assertThat(repos.businessPartner.findById(partnerId).orElseThrow().isProvisioned()).isTrue();
        assertThat(didSlotCount()).isEqualTo(1);
        var provisioned = repos.order.findById(order.getId()).orElseThrow();
        assertThat(provisioned.getProvisionedAt()).isNotNull();
        assertThat(provisioned.getVersion()).isEqualTo(order.getVersion() + 1);
        verify(transactionalOutbox).sendMessage(any(TiBusinessPartnerUpdatedEvent.class), any(), anyString());
    }

    @Test
    void baseRegistration_provisionedTwice_happensOnce() {
        saveInactivePartner();
        var order = saveSettledOrder(ProductType.BASE_REGISTRATION, null);

        orderService.provisionOrder(order.getId());
        var provisionedAt = repos.order.findById(order.getId()).orElseThrow().getProvisionedAt();
        orderService.provisionOrder(order.getId());

        assertThat(didSlotCount()).isEqualTo(1);
        assertThat(repos.order.findById(order.getId()).orElseThrow().getProvisionedAt()).isEqualTo(provisionedAt);
    }

    @Test
    void baseRegistration_partnerAlreadyProvisioned_failsWithoutMarkingOrderAsProvisioned() {
        saveActivePartner();
        var order = saveSettledOrder(ProductType.BASE_REGISTRATION, null);
        var event = settledEvent(order.getId());

        assertThatThrownBy(() -> processor.process(event))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining(order.getId().toString())
            .hasMessageContaining(partnerId.toString());

        assertThat(didSlotCount()).isZero();
        assertThat(repos.order.findById(order.getId()).orElseThrow().getProvisionedAt()).isNull();
    }

    @Test
    void orderWaitingForPayment_isNotProvisioned() {
        saveActivePartner();
        var order = repos.order.saveAndFlush(new Order(UUID.randomUUID(), partnerId, ProductType.ADDITIONAL_DID));

        orderService.provisionOrder(order.getId());

        assertThat(didSlotCount()).isZero();
        assertThat(repos.order.findById(order.getId()).orElseThrow().getProvisionedAt()).isNull();
    }

    @Test
    void unknownOrder_fails() {
        var unknownOrderId = UUID.randomUUID();

        assertThatThrownBy(() -> orderService.provisionOrder(unknownOrderId))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessageContaining(unknownOrderId.toString());

        assertThat(repos.order.findAll()).isEmpty();
    }

    @Test
    void additionalDid_underTheLimit_createsOneDidSlot() {
        saveActivePartner();
        var order = saveSettledOrder(ProductType.ADDITIONAL_DID, null);

        orderService.provisionOrder(order.getId());

        assertThat(didSlotCount()).isEqualTo(1);
        assertThat(repos.order.findById(order.getId()).orElseThrow().getProvisionedAt()).isNotNull();
    }

    @Test
    void additionalDid_limitReachedSinceOrdering_createsNothing_andStaysUnprovisioned() {
        saveActivePartner();
        orderService.provisionOrder(saveSettledOrder(ProductType.ADDITIONAL_DID, null).getId());
        orderService.provisionOrder(saveSettledOrder(ProductType.ADDITIONAL_DID, null).getId());
        var orderId = saveSettledOrder(ProductType.ADDITIONAL_DID, null).getId();

        assertThatThrownBy(() -> orderService.provisionOrder(orderId))
            .isInstanceOf(DidLimitExceededException.class)
            .hasMessage("Object count limit reached.");

        assertThat(didSlotCount()).isEqualTo(2);
        assertThat(repos.order.findById(orderId).orElseThrow().getProvisionedAt()).isNull();
    }

    @Test
    void trustRegistration_submitsTheSubmissionForTheFirstTime() {
        saveActivePartner();
        var submission = saveSubmission(TrustOnboardingSubmissionStatus.UNSUBMITTED);
        var order = saveSettledOrder(ProductType.TRUST_REGISTRATION, submission.getId());

        orderService.provisionOrder(order.getId());

        var submitted = repos.trustOnboardingSubmission.findById(submission.getId()).orElseThrow();
        assertThat(submitted.getStatus()).isEqualTo(TrustOnboardingSubmissionStatus.SUBMITTED);
        assertThat(submitted.getSubmissionCount()).isEqualTo(1);
        assertThat(submitted.isResubmission()).isTrue();
        verify(transactionalOutbox).sendMessage(
            any(TiTrustOnboardingSubmissionAcceptedEvent.class),
            any(),
            anyString()
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    // The legacy submit stays tested until it is removed together with its endpoint.
    @SuppressWarnings("java:S5738")
    void trustRegistration_legacySubmitAlreadyDelivered_completesOrderWithoutSubmittingAgain(boolean preExpandWriter) {
        saveActivePartner();
        var submission = saveSubmission(TrustOnboardingSubmissionStatus.UNSUBMITTED);
        var order = saveSettledOrder(ProductType.TRUST_REGISTRATION, submission.getId());
        trustOnboardingService.submit(submission.getId(), new TrustOnboardingSubmitRequestDto(submission.getVersion()));
        if (preExpandWriter) {
            // The previous CBS release wrote submitted_at but did not maintain submission_count.
            jdbcTemplate.update(
                "UPDATE trust_onboarding_submission SET submission_count = DEFAULT WHERE id = ?",
                submission.getId()
            );
        }
        var previouslySubmitted = repos.trustOnboardingSubmission.findById(submission.getId()).orElseThrow();
        assertThat(previouslySubmitted.getStatus()).isEqualTo(TrustOnboardingSubmissionStatus.SUBMITTED);

        processor.process(settledEvent(order.getId()));

        var reloaded = repos.trustOnboardingSubmission.findById(submission.getId()).orElseThrow();
        assertThat(reloaded.getVersion()).isEqualTo(previouslySubmitted.getVersion());
        assertThat(reloaded.getSubmissionCount()).isEqualTo(preExpandWriter ? 0 : 1);
        assertThat(repos.order.findById(order.getId()).orElseThrow().getProvisionedAt()).isNotNull();
        verify(transactionalOutbox).sendMessage(
            any(TiTrustOnboardingSubmissionAcceptedEvent.class),
            any(),
            anyString()
        );
        verify(transactionalOutbox).sendMessage(any(TiSendEmailCommand.class), any(), anyString());
    }

    @Test
    void trustRegistration_submissionTimedOutSinceOrdering_isNotSubmitted_andStaysUnprovisioned() {
        saveActivePartner();
        var submission = saveSubmission(TrustOnboardingSubmissionStatus.UNSUBMITTED_TIMEOUT);
        var orderId = saveSettledOrder(ProductType.TRUST_REGISTRATION, submission.getId()).getId();

        assertThatThrownBy(() -> orderService.provisionOrder(orderId))
            .isInstanceOf(SubmissionNotSubmittableException.class)
            .hasMessageContaining(TrustOnboardingSubmissionStatus.UNSUBMITTED_TIMEOUT.name());

        var notSubmitted = repos.trustOnboardingSubmission.findById(submission.getId()).orElseThrow();
        assertThat(notSubmitted.getStatus()).isEqualTo(TrustOnboardingSubmissionStatus.UNSUBMITTED_TIMEOUT);
        assertThat(notSubmitted.getSubmissionCount()).isZero();
        assertThat(repos.order.findById(orderId).orElseThrow().getProvisionedAt()).isNull();
        verify(transactionalOutbox, never()).sendMessage(
            any(TiTrustOnboardingSubmissionAcceptedEvent.class),
            any(),
            anyString()
        );
    }

    @Test
    void processor_redeliveredEvent_provisionsOnce() {
        saveActivePartner();
        var order = saveSettledOrder(ProductType.ADDITIONAL_DID, null);
        var event = settledEvent(order.getId());

        processor.process(event);
        processor.process(event);

        assertThat(didSlotCount()).isEqualTo(1);
    }

    @Test
    void processor_failedEvent_canBeSentAgainOnceTheCauseIsFixed() {
        saveActivePartner();
        // a failed provisioning rolls back its idempotence record, so the error handling service can resend it
        var submission = saveSubmission(TrustOnboardingSubmissionStatus.UNSUBMITTED_TIMEOUT);
        var order = saveSettledOrder(ProductType.TRUST_REGISTRATION, submission.getId());
        var event = settledEvent(order.getId());
        assertThatThrownBy(() -> processor.process(event)).isInstanceOf(SubmissionNotSubmittableException.class);

        jdbcTemplate.update(
            "UPDATE trust_onboarding_submission SET status = 'UNSUBMITTED' WHERE id = ?",
            submission.getId()
        );
        processor.process(event);

        assertThat(repos.trustOnboardingSubmission.findById(submission.getId()).orElseThrow().getStatus()).isEqualTo(
            TrustOnboardingSubmissionStatus.SUBMITTED
        );
        assertThat(repos.order.findById(order.getId()).orElseThrow().getProvisionedAt()).isNotNull();
    }

    private Order saveSettledOrder(ProductType productType, UUID trustOnboardingSubmissionId) {
        var order = new Order(UUID.randomUUID(), partnerId, productType, trustOnboardingSubmissionId);
        order.settlePaid();
        return repos.order.saveAndFlush(order);
    }

    private TrustOnboardingSubmission saveSubmission(TrustOnboardingSubmissionStatus status) {
        var submission = repos.trustOnboardingSubmission.saveAndFlush(
            TrustOnboardingSubmissionTestData.trustOnboardingSubmission(UUID.randomUUID(), partnerId, status)
        );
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

    private long didSlotCount() {
        return repos.identifierEntry
            .findAll()
            .stream()
            .filter(entry -> entry.getBusinessEntityId().equals(partnerId))
            .count();
    }

    private void saveActivePartner() {
        repos.businessPartner.saveAndFlush(BusinessEntityTestData.businessPartnerOfTypeBusiness(partnerId));
    }

    private void saveInactivePartner() {
        repos.businessPartner.saveAndFlush(
            BusinessEntityTestData.unprovisionedBusinessPartner(
                BusinessEntityTestData.businessPartnerOfTypeBusiness(partnerId)
            )
        );
    }

    private static TiOrderSettledEvent settledEvent(UUID orderId) {
        return TiOrderSettledEventBuilder.create().idempotenceId(orderId.toString()).orderId(orderId).build();
    }
}
