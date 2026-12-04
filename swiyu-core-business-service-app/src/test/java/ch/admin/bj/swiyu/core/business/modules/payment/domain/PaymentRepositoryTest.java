package ch.admin.bj.swiyu.core.business.modules.payment.domain;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.admin.bit.jeap.starter.db.config.FlywayMigrationConfiguration;
import ch.admin.bj.swiyu.core.business.common.persistence.CorePersistenceConfig;
import ch.admin.bj.swiyu.core.business.test.DataJpaTestConfiguration;
import ch.admin.bj.swiyu.core.business.test.OrderTestData;
import ch.admin.bj.swiyu.core.business.test.PaymentTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("test")
@DataJpaTest
@WithAllTestContainerInitializers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(
    {
        DataJpaTestConfiguration.class,
        TestRepositories.class,
        FlywayMigrationConfiguration.class,
        CorePersistenceConfig.class,
    }
)
class PaymentRepositoryTest {

    private static final String REFERENCE_ID = "P-ABC12345";

    @Autowired
    TestRepositories repos;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private UUID orderOfA;
    private UUID orderOfB;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
        insertTestBusinessPartners(repos.businessPartner);
        orderOfA = repos.order.saveAndFlush(OrderTestData.baseRegistrationOrder(ENTITY_A)).getId();
        orderOfB = repos.order.saveAndFlush(OrderTestData.baseRegistrationOrder(ENTITY_B)).getId();
    }

    @Test
    void findByReferenceId_existing_returnsPayment() {
        repos.payment.saveAndFlush(PaymentTestData.pendingPayment(ENTITY_A, orderOfA, REFERENCE_ID));

        var found = repos.payment.findByReferenceId(REFERENCE_ID);

        assertThat(found).isPresent();
        assertThat(found.get().getReferenceId()).isEqualTo(REFERENCE_ID);
    }

    @Test
    void findByReferenceId_notExisting_returnsEmpty() {
        var found = repos.payment.findByReferenceId("P-NOTEXIST");

        assertThat(found).isEmpty();
    }

    @Test
    void save_unknownOrder_isRejected() {
        var payment = PaymentTestData.pendingPayment(ENTITY_A, UUID.randomUUID(), REFERENCE_ID);

        assertThatThrownBy(() -> repos.payment.saveAndFlush(payment))
            .isInstanceOf(DataIntegrityViolationException.class)
            .hasStackTraceContaining("payment_order_id_fk");
    }

    @Test
    void save_unknownBusinessPartner_isRejected() {
        var payment = PaymentTestData.pendingPayment(UUID.randomUUID(), orderOfA, REFERENCE_ID);

        assertThatThrownBy(() -> repos.payment.saveAndFlush(payment))
            .isInstanceOf(DataIntegrityViolationException.class)
            .hasStackTraceContaining("payment_business_partner_id_fk");
    }

    @Test
    void deleteByBusinessPartnerId_keepsThePaymentsOfOtherPartners() {
        // a failed attempt and a new one: only one PENDING payment per partner and product is allowed
        var failed = PaymentTestData.pendingPayment(ENTITY_A, orderOfA, "P-AAAAAAA1");
        failed.markAsFailed();
        repos.payment.saveAndFlush(failed);
        repos.payment.saveAndFlush(PaymentTestData.pendingPayment(ENTITY_A, orderOfA, "P-AAAAAAA2"));
        var paymentOfB = repos.payment.saveAndFlush(PaymentTestData.pendingPayment(ENTITY_B, orderOfB, "P-BBBBBBB1"));

        repos.payment.deleteByBusinessPartnerId(ENTITY_A);

        assertThat(repos.payment.findAll()).extracting(Payment::getId).containsExactly(paymentOfB.getId());
    }

    @Test
    void findPendingPaymentIdsToReconcile_onlyPendingPaymentsWithExpiredSessionInsideTheWindow_oldestFirst() {
        var now = Instant.now();
        // session running, the user may still be paying
        payment("P-00000001", Duration.ofMinutes(30), Duration.ofMinutes(10), PaymentStatus.PENDING);
        // expired, but inside the grace period
        payment("P-00000002", Duration.ofMinutes(30), Duration.ofMinutes(-2), PaymentStatus.PENDING);
        var expired = payment("P-00000003", Duration.ofMinutes(40), Duration.ofMinutes(-10), PaymentStatus.PENDING);
        var expiredLongAgo = payment("P-00000004", Duration.ofHours(23), Duration.ofHours(-22), PaymentStatus.PENDING);
        // outside the lookback window
        payment("P-00000005", Duration.ofHours(25), Duration.ofHours(-24), PaymentStatus.PENDING);
        // session expired, but already final
        payment("P-00000006", Duration.ofMinutes(40), Duration.ofMinutes(-10), PaymentStatus.FAILED);

        var found = repos.payment.findPendingPaymentIdsToReconcile(
            now.minus(Duration.ofMinutes(5)),
            now.minus(Duration.ofHours(24)),
            Pageable.ofSize(50)
        );

        assertThat(found).containsExactly(expiredLongAgo.getId(), expired.getId());
    }

    @Test
    void findPendingPaymentIdsToReconcile_withoutSession_qualifiesByCreationTime() {
        var now = Instant.now();
        // no session, e.g. Initialize result never stored
        var withoutSession = payment("P-00000001", Duration.ofMinutes(10), null, PaymentStatus.PENDING);
        // no session yet, just created
        payment("P-00000002", Duration.ofMinutes(2), null, PaymentStatus.PENDING);

        var found = repos.payment.findPendingPaymentIdsToReconcile(
            now.minus(Duration.ofMinutes(5)),
            now.minus(Duration.ofHours(24)),
            Pageable.ofSize(50)
        );

        assertThat(found).containsExactly(withoutSession.getId());
    }

    @Test
    void findPendingPaymentIdsToReconcile_respectsBatchSize() {
        var now = Instant.now();
        var oldest = payment("P-00000001", Duration.ofHours(3), Duration.ofHours(-2), PaymentStatus.PENDING);
        var middle = payment("P-00000002", Duration.ofHours(2), Duration.ofHours(-1), PaymentStatus.PENDING);
        payment("P-00000003", Duration.ofHours(1), Duration.ofMinutes(-30), PaymentStatus.PENDING);

        var found = repos.payment.findPendingPaymentIdsToReconcile(
            now.minus(Duration.ofMinutes(5)),
            now.minus(Duration.ofHours(24)),
            Pageable.ofSize(2)
        );

        assertThat(found).containsExactly(oldest.getId(), middle.getId());
    }

    /**
     * Payment created {@code age} ago, session expires in {@code expiresIn} (negative = expired, null = no
     * session). Own business partner each, as only one PENDING payment per partner and product is allowed.
     */
    private Payment payment(String referenceId, Duration age, Duration expiresIn, PaymentStatus status) {
        var order = OrderTestData.savedOrderOfNewPartner(repos);
        var payment = PaymentTestData.pendingPayment(order.getBusinessPartnerId(), order.getId(), referenceId);
        if (expiresIn != null) {
            payment.applySaferpayInitialization("token", Instant.now().plus(expiresIn), "https://saferpay/redirect");
        }
        if (status == PaymentStatus.FAILED) {
            payment.markAsFailed();
        }
        repos.payment.saveAndFlush(payment);
        // backdate createdAt (set by auditing); Hibernate stores Instants as UTC
        jdbcTemplate.update(
            "UPDATE payment SET created_at = ? WHERE id = ?",
            LocalDateTime.ofInstant(Instant.now().minus(age), ZoneOffset.UTC),
            payment.getId()
        );
        return payment;
    }
}
