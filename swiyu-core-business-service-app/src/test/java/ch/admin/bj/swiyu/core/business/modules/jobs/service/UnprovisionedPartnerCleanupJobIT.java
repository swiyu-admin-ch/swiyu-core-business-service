package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import ch.admin.bit.jeap.audit.transactional.outbox.CreateAuditRecordCommandTransactionOutboxSender;
import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher;
import ch.admin.bj.swiyu.core.business.common.audit.AuditTrigger;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.management.domain.pams.PamsClient;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Payment;
import ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData;
import ch.admin.bj.swiyu.core.business.test.OrderTestData;
import ch.admin.bj.swiyu.core.business.test.PaymentTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** The job with the real offboarding against all databases. The grace period is seven days in the test profile. */
@ActiveProfiles("test")
@SpringBootTest
@WithAllTestContainerInitializers
@WithJeapAuthenticationToken(username = "test")
class UnprovisionedPartnerCleanupJobIT {

    private static final Duration PAST_GRACE_PERIOD = Duration.ofDays(8);

    @Autowired
    UnprovisionedPartnerCleanupJob job;

    @Autowired
    TestRepositories repos;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    BusinessPartnerService businessPartnerService;

    @MockitoBean
    PamsClient pamsClient;

    // The senders are mocked, not the publishers: the real audit and event building stays in the test.
    @MockitoBean
    CreateAuditRecordCommandTransactionOutboxSender auditRecordSender;

    @MockitoBean
    TransactionalOutbox outbox;

    @MockitoSpyBean
    AuditPublisher auditPublisher;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
    }

    @Test
    void abandonedPartnerIsRemovedAsTheSystem() {
        // GIVEN an unprovisioned partner past the grace period
        var partnerId = saveUnprovisionedPartner(PAST_GRACE_PERIOD);

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the partner is removed through the offboarding, audited as the system
        assertThat(repos.businessPartner.findById(partnerId)).isEmpty();
        verify(pamsClient).deleteBusinessPartner(partnerId.toString());
        verify(auditPublisher).businessPartnerDeleted(
            eq(partnerId.toString()),
            any(),
            any(),
            any(AuditTrigger.SystemComponent.class)
        );
    }

    @Test
    void unpaidOrderAndFailedPaymentAreRemovedWithThePartner() {
        // GIVEN an abandoned partner with an unpaid order and a failed payment
        var partnerId = saveUnprovisionedPartner(PAST_GRACE_PERIOD);
        var order = repos.order.saveAndFlush(OrderTestData.baseRegistrationOrder(partnerId));
        savePayment(partnerId, order, Payment::markAsFailed);

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the order and the payment are removed with the partner
        assertThat(repos.businessPartner.findById(partnerId)).isEmpty();
        assertThat(repos.order.count()).isZero();
        assertThat(repos.payment.count()).isZero();
    }

    @Test
    void partnerWithinTheGracePeriodIsKept() {
        // GIVEN an unprovisioned partner still within the grace period
        var partnerId = saveUnprovisionedPartner(Duration.ofDays(6));

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the partner is kept
        assertThat(repos.businessPartner.findById(partnerId)).isPresent();
    }

    @Test
    void activePartnerIsKept() {
        // GIVEN an active partner past the grace period
        var partnerId = UUID.randomUUID();
        repos.businessPartner.saveAndFlush(BusinessEntityTestData.businessPartnerOfTypeBusiness(partnerId));
        backdate(partnerId, PAST_GRACE_PERIOD);

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the partner is kept
        assertThat(repos.businessPartner.findById(partnerId)).isPresent();
    }

    @Test
    void partnerWithAPendingPaymentIsKept() {
        // GIVEN an unprovisioned partner past the grace period with a pending payment
        var partnerId = saveUnprovisionedPartner(PAST_GRACE_PERIOD);
        var order = repos.order.saveAndFlush(OrderTestData.baseRegistrationOrder(partnerId));
        savePayment(partnerId, order, payment -> {});

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the partner and its payment are kept
        assertThat(repos.businessPartner.findById(partnerId)).isPresent();
        assertThat(repos.payment.count()).isOne();
    }

    @Test
    void partnerWithASucceededPaymentIsKept() {
        // GIVEN an unprovisioned partner past the grace period with a succeeded payment
        var partnerId = saveUnprovisionedPartner(PAST_GRACE_PERIOD);
        var order = repos.order.saveAndFlush(OrderTestData.baseRegistrationOrder(partnerId));
        savePayment(partnerId, order, payment ->
            payment.markAsSucceeded("tx-1", Instant.now(), "VISA", "Holder", true)
        );

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the partner is kept
        assertThat(repos.businessPartner.findById(partnerId)).isPresent();
    }

    @Test
    void partnerWithASettledOrderIsKept() {
        // GIVEN an unprovisioned partner past the grace period with a settled order
        var partnerId = saveUnprovisionedPartner(PAST_GRACE_PERIOD);
        var order = new Order(UUID.randomUUID(), partnerId, ProductType.BASE_REGISTRATION);
        order.settlePaid();
        repos.order.saveAndFlush(order);

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the partner and its order are kept
        assertThat(repos.businessPartner.findById(partnerId)).isPresent();
        assertThat(repos.order.count()).isOne();
    }

    @Test
    void partnerLockedAgainstHardDeleteIsKept() {
        // GIVEN an unprovisioned governmental partner past the grace period, which is locked against hard delete
        var partnerId = UUID.randomUUID();
        repos.businessPartner.saveAndFlush(
            BusinessEntityTestData.unprovisionedBusinessPartner(
                BusinessEntityTestData.businessPartnerOfTypeGov(partnerId)
            )
        );
        backdate(partnerId, PAST_GRACE_PERIOD);

        // WHEN the candidates are looked up and the job runs
        var candidates = businessPartnerService.findUnprovisionedBefore(Instant.now());
        job.removeUnprovisionedPartners();

        // THEN it is not even a candidate, as removing it would fail on the safeguard on every run, and it is kept
        assertThat(candidates).doesNotContain(partnerId);
        assertThat(repos.businessPartner.findById(partnerId)).isPresent();
        verify(auditPublisher, never()).businessPartnerDeleted(any(), any(), any(), any());
    }

    @Test
    void aFailingPartnerDoesNotStopTheOthers_andIsRemovedOnTheNextRun() {
        // GIVEN two abandoned partners, and PAMS fails for the first one
        var failingPartnerId = saveUnprovisionedPartner(PAST_GRACE_PERIOD);
        var otherPartnerId = saveUnprovisionedPartner(PAST_GRACE_PERIOD);
        doThrow(new IllegalStateException("PAMS unavailable"))
            .when(pamsClient)
            .deleteBusinessPartner(failingPartnerId.toString());

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the first partner stays and the other one is removed
        assertThat(repos.businessPartner.findById(failingPartnerId)).isPresent();
        assertThat(repos.businessPartner.findById(otherPartnerId)).isEmpty();

        // WHEN PAMS works again and the job runs once more
        reset(pamsClient);
        job.removeUnprovisionedPartners();

        // THEN the first partner is removed as well
        assertThat(repos.businessPartner.findById(failingPartnerId)).isEmpty();
    }

    private UUID saveUnprovisionedPartner(Duration age) {
        var partnerId = UUID.randomUUID();
        repos.businessPartner.saveAndFlush(
            BusinessEntityTestData.unprovisionedBusinessPartner(
                BusinessEntityTestData.businessPartnerOfTypeBusiness(partnerId)
            )
        );
        backdate(partnerId, age);
        return partnerId;
    }

    /** Auditing stamps the creation time, so it is moved back directly in the database. */
    private void backdate(UUID partnerId, Duration age) {
        jdbcTemplate.update(
            "UPDATE business_entity SET created_at = ? WHERE id = ?",
            Timestamp.from(Instant.now().minus(age)),
            partnerId
        );
    }

    private void savePayment(UUID partnerId, Order order, Consumer<Payment> state) {
        var payment = PaymentTestData.pendingPayment(
            partnerId,
            order.getId(),
            "ref-" + partnerId.toString().substring(0, 8)
        );
        state.accept(payment);
        repos.payment.saveAndFlush(payment);
    }
}
