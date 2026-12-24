package ch.admin.bj.swiyu.core.business.modules.dataimport.service;

import static ch.admin.bj.swiyu.core.business.common.security.SystemUserAuthenticationSupport.setSystemSecurityContext;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ch.admin.bj.swiyu.antivirus.client.api.ScanApi;
import ch.admin.bj.swiyu.antivirus.client.model.ScanResult;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.dataimport.domain.DemoOrderData;
import ch.admin.bj.swiyu.core.business.modules.dataimport.domain.DemoPaymentData;
import ch.admin.bj.swiyu.core.business.modules.management.domain.pams.PamsClient;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderStatus;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Payment;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentStatus;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionType;
import ch.admin.bj.swiyu.core.business.test.OrderTestData;
import ch.admin.bj.swiyu.core.business.test.PaymentTestData;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@ActiveProfiles({ "test", "test-data-injection" })
@SpringBootTest
@WithAllTestContainerInitializers
class DemoDataImportServiceIT {

    @Autowired
    DemoDataImportService demoDataImportService;

    @Autowired
    TestRepositories repos;

    @MockitoBean
    ScanApi scanApi;

    @MockitoBean
    ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher auditPublisher;

    @MockitoBean
    ch.admin.bj.swiyu.core.business.common.did.DidPublicKeyLoader didPublicKeyLoader;

    @MockitoBean
    PamsClient pamsClient;

    @BeforeEach
    void setUp() {
        repos.truncateTables();

        when(scanApi.scanGet(any())).thenReturn(
            List.of(
                new ScanResult()
                    .result("OK")
                    .requestID(UUID.randomUUID())
                    .description("description")
                    .clamavVersion("clamav-v1")
                    .clamavDatabaseVersion("clamav-db-v1")
            )
        );
    }

    @Test
    void generatedOrdersAndPayments_canBeReimported() {
        setSystemSecurityContext();
        demoDataImportService.generateBusinessPartners();
        demoDataImportService.generateOrdersAndPayments();

        demoDataImportService.generateOrdersAndPayments();

        assertThat(repos.order.findAll()).hasSize(DemoOrderData.ORDERS.size());
        assertThat(repos.order.findAll()).extracting(Order::getStatus).containsOnly(OrderStatus.SETTLED);
        assertThat(repos.payment.findAll()).hasSize(DemoPaymentData.PAYMENTS.size());
        assertThat(repos.payment.findAll())
            .extracting(Payment::getStatus)
            .containsOnly(PaymentStatus.FAILED, PaymentStatus.SUCCEEDED);
        assertThat(repos.payment.findAll()).extracting(Payment::getOrderId).isSubsetOf(DemoOrderData.ids());
    }

    @Test
    void generatedOrders_areAllPaidProvisionedAndNotOpen() {
        setSystemSecurityContext();
        demoDataImportService.generateBusinessPartners();
        demoDataImportService.generateOrdersAndPayments();

        for (var demoOrder : DemoOrderData.ORDERS) {
            var partnerId = demoOrder.businessPartnerId();
            assertThat(repos.order.findOpenOrders(partnerId, ProductType.BASE_REGISTRATION)).isEmpty();
            assertThat(repos.order.findById(demoOrder.id()).orElseThrow().getProvisionedAt()).isNotNull();
            assertThat(repos.payment.findAll())
                .filteredOn(payment -> payment.getOrderId().equals(demoOrder.id()))
                .extracting(Payment::getStatus)
                .contains(PaymentStatus.SUCCEEDED);
        }
    }

    @Test
    void generatedOrdersAndPayments_partnerWithOrderOfTester_isSkipped() {
        setSystemSecurityContext();
        demoDataImportService.generateBusinessPartners();
        var demoPartnerId = DemoOrderData.WANTS_TO_BE_TRUSTED.businessPartnerId();
        var testerOrder = repos.order.saveAndFlush(OrderTestData.baseRegistrationOrder(demoPartnerId));
        var testerPayment = repos.payment.saveAndFlush(
            PaymentTestData.pendingPayment(demoPartnerId, testerOrder.getId(), "P-0000FFFF")
        );

        demoDataImportService.generateOrdersAndPayments();

        assertThat(repos.order.findAll())
            .filteredOn(order -> order.getBusinessPartnerId().equals(demoPartnerId))
            .extracting(Order::getId)
            .containsExactly(testerOrder.getId());
        assertThat(repos.payment.findAll())
            .filteredOn(payment -> payment.getBusinessPartnerId().equals(demoPartnerId))
            .extracting(Payment::getId)
            .containsExactly(testerPayment.getId());
        assertThat(repos.order.findAll()).hasSize(DemoOrderData.ORDERS.size());
    }

    @Test
    void generatedSubmissionsPersistTheirType() {
        setSystemSecurityContext();
        demoDataImportService.generateBusinessPartners();
        demoDataImportService.generateTrustOnboardingSubmissions();

        var renewal = repos.trustOnboardingSubmission.findById(UUID.fromString("4b1a77c2-9d3e-4f2a-8c5d-1e0b6f7a8c9d"));
        assertThat(renewal).isPresent();
        assertThat(renewal.orElseThrow().getType()).isEqualTo(TrustOnboardingSubmissionType.RENEWAL);

        var profileChange = repos.trustOnboardingSubmission.findById(
            UUID.fromString("3299cd25-8bab-47b7-9d46-f740be76e57e")
        );
        assertThat(profileChange).isPresent();
        assertThat(profileChange.orElseThrow().getType()).isEqualTo(
            TrustOnboardingSubmissionType.PROFILE_CHANGE_MANDATORY
        );
    }

    @Test
    void reimportingDemoData_overwritesThePartnersAndReappliesTheIdentities() {
        setSystemSecurityContext();
        demoDataImportService.generateBusinessPartners();
        demoDataImportService.generateBusinessPartnerIdentities();
        var identityCount = repos.businessPartnerIdentity.count();
        assertThat(identityCount).isPositive();

        // re-import over the existing partners and identities
        demoDataImportService.generateBusinessPartners();
        demoDataImportService.generateBusinessPartnerIdentities();

        assertThat(repos.businessPartnerIdentity.count()).isEqualTo(identityCount);
    }
}
