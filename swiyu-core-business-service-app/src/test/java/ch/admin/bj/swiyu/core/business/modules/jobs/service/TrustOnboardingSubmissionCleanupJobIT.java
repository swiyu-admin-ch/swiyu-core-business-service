package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import static ch.admin.bj.swiyu.core.business.test.TrustOnboardingSubmissionTestData.trustOnboardingSubmission;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderStatus;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.ProductNotAvailableException;
import ch.admin.bj.swiyu.core.business.modules.order.service.OrderService;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionDomainService;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionStatus;
import ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import java.net.MalformedURLException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("test")
@SpringBootTest
@WithJeapAuthenticationToken(username = "Test")
@WithAllTestContainerInitializers
class TrustOnboardingSubmissionCleanupJobIT {

    @Autowired
    private TestRepositories testRepositories;

    @Autowired
    private TrustOnboardingSubmissionDomainService trustOnboardingSubmissionDomainService;

    @Autowired
    private TrustOnboardingSubmissionCleanupJob job;

    @Autowired
    private OrderService orderService;

    @BeforeEach
    void setUp() {
        testRepositories.truncateTables();
        BusinessEntityTestData.insertTestBusinessPartners(testRepositories.businessPartner);
    }

    @Test
    void testTrustOnboardingSubmissionTimesOut() {
        var tosA = trustOnboardingSubmission(
            UUID.randomUUID(),
            BusinessEntityTestData.ENTITY_A,
            Instant.now().minus(Duration.ofDays(1000))
        );
        var tosB = trustOnboardingSubmission(UUID.randomUUID(), BusinessEntityTestData.ENTITY_B);
        testRepositories.trustOnboardingSubmission.saveAll(List.of(tosA, tosB));
        // validate everything is unsubmitted
        var tosACheck = trustOnboardingSubmissionDomainService.getTrustOnboardingSubmission(tosA.getId());
        var tosBCheck = trustOnboardingSubmissionDomainService.getTrustOnboardingSubmission(tosB.getId());
        assertThat(tosACheck.getStatus()).isEqualTo(TrustOnboardingSubmissionStatus.UNSUBMITTED);
        assertThat(tosBCheck.getStatus()).isEqualTo(TrustOnboardingSubmissionStatus.UNSUBMITTED);

        // Run the scheduler
        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        // validate tosA was expired
        tosACheck = trustOnboardingSubmissionDomainService.getTrustOnboardingSubmission(tosA.getId());
        tosBCheck = trustOnboardingSubmissionDomainService.getTrustOnboardingSubmission(tosB.getId());
        assertThat(tosACheck.getStatus()).isEqualTo(TrustOnboardingSubmissionStatus.UNSUBMITTED_TIMEOUT);
        assertThat(tosBCheck.getStatus()).isEqualTo(TrustOnboardingSubmissionStatus.UNSUBMITTED);
    }

    @Test
    void unpaidOrderExpiresWithItsTimedOutSubmission() {
        var order = saveTrustOrder(saveSubmission(timedOut()));

        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        var expired = testRepositories.order.findById(order.getId()).orElseThrow();
        assertThat(expired.getStatus()).isEqualTo(OrderStatus.EXPIRED);
        assertThat(expired.getExpiredAt()).isNotNull();
        assertThat(expired.isPaid()).isFalse();
        assertThat(expired.getAuditMetadata().getLastModifiedBy()).isEqualTo("SYSTEM");
    }

    @Test
    void ordersExpireWithoutAnAuthenticatedUser_asInTheSchedulerThread() {
        var order = saveTrustOrder(saveSubmission(timedOut()));
        var testAuthentication = SecurityContextHolder.getContext().getAuthentication();
        SecurityContextHolder.clearContext();
        try {
            job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        } finally {
            SecurityContextHolder.getContext().setAuthentication(testAuthentication);
        }
        assertThat(statusOf(order)).isEqualTo(OrderStatus.EXPIRED);
    }

    @Test
    void unpaidOrderOfASubmissionThatHasNotTimedOutStaysOpen() {
        var order = saveTrustOrder(saveSubmission(Instant.now()));

        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        assertThat(statusOf(order)).isEqualTo(OrderStatus.PAYMENT_REQUIRED);
    }

    @Test
    void paidOrderNeverExpires() {
        var submissionId = saveSubmission(timedOut());
        var order = new Order(UUID.randomUUID(), savePartner(), ProductType.TRUST_REGISTRATION, submissionId);
        order.settlePaid();
        testRepositories.order.saveAndFlush(order);

        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        var settled = testRepositories.order.findById(order.getId()).orElseThrow();
        assertThat(settled.getStatus()).isEqualTo(OrderStatus.SETTLED);
        assertThat(settled.getExpiredAt()).isNull();
    }

    @Test
    void additionalDidOrderNeverExpires() {
        saveTrustOrder(saveSubmission(timedOut()));
        var order = testRepositories.order.saveAndFlush(
            new Order(UUID.randomUUID(), savePartner(), ProductType.ADDITIONAL_DID)
        );

        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        assertThat(statusOf(order)).isEqualTo(OrderStatus.PAYMENT_REQUIRED);
    }

    @Test
    void aSecondRunLeavesAnExpiredOrderAsItIs() {
        var order = saveTrustOrder(saveSubmission(timedOut()));
        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();
        var firstExpiry = testRepositories.order.findById(order.getId()).orElseThrow();

        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        var afterSecondRun = testRepositories.order.findById(order.getId()).orElseThrow();
        assertThat(afterSecondRun.getStatus()).isEqualTo(OrderStatus.EXPIRED);
        assertThat(afterSecondRun.getExpiredAt()).isEqualTo(firstExpiry.getExpiredAt());
        assertThat(afterSecondRun.getVersion()).isEqualTo(firstExpiry.getVersion());
    }

    @Test
    void expiredOrderCannotBePaid() throws MalformedURLException {
        var order = saveTrustOrder(saveSubmission(timedOut()));
        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();
        var partnerId = order.getBusinessPartnerId();
        var orderId = order.getId();
        var returnUrl = URI.create("https://portal.example/return").toURL();

        assertThatThrownBy(() -> orderService.initiateOrderPayment(partnerId, orderId, returnUrl))
            .isInstanceOf(ProductNotAvailableException.class)
            .hasMessageContaining("EXPIRED");
        assertThat(testRepositories.payment.count()).isZero();
    }

    private static Instant timedOut() {
        return Instant.now().minus(Duration.ofDays(1000));
    }

    private UUID savePartner() {
        var partnerId = UUID.randomUUID();
        testRepositories.businessPartner.saveAndFlush(BusinessEntityTestData.businessPartnerOfTypeBusiness(partnerId));
        return partnerId;
    }

    private UUID saveSubmission(Instant initiatedAt) {
        return testRepositories.trustOnboardingSubmission
            .saveAndFlush(trustOnboardingSubmission(UUID.randomUUID(), savePartner(), initiatedAt))
            .getId();
    }

    /** An unpaid trust registration order of the submission's partner. */
    private Order saveTrustOrder(UUID submissionId) {
        var partnerId = testRepositories.trustOnboardingSubmission.findById(submissionId).orElseThrow().getPartnerId();
        return testRepositories.order.saveAndFlush(
            new Order(UUID.randomUUID(), partnerId, ProductType.TRUST_REGISTRATION, submissionId)
        );
    }

    private OrderStatus statusOf(Order order) {
        return testRepositories.order.findById(order.getId()).orElseThrow().getStatus();
    }
}
