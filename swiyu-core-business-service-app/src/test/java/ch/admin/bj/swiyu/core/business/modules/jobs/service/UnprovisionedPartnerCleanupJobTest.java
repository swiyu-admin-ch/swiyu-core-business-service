package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.admin.bj.swiyu.core.business.common.audit.AuditSupport;
import ch.admin.bj.swiyu.core.business.common.audit.AuditTrigger;
import ch.admin.bj.swiyu.core.business.common.security.SystemUserAuthentication;
import ch.admin.bj.swiyu.core.business.modules.jobs.config.UnprovisionedPartnerCleanupJobProperties;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.offboarding.service.OffboardingService;
import ch.admin.bj.swiyu.core.business.modules.order.service.OrderService;
import ch.admin.bj.swiyu.core.business.modules.payment.service.PaymentService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

class UnprovisionedPartnerCleanupJobTest {

    private static final AuditTrigger SYSTEM_TRIGGER = new AuditTrigger.SystemComponent("BJ", "cbs", "SYSTEM");

    private final BusinessPartnerService businessPartnerService = mock(BusinessPartnerService.class);
    private final PaymentService paymentService = mock(PaymentService.class);
    private final OrderService orderService = mock(OrderService.class);
    private final OffboardingService offboardingService = mock(OffboardingService.class);
    private final AuditSupport auditSupport = mock(AuditSupport.class);
    private final UnprovisionedPartnerCleanupJob job = new UnprovisionedPartnerCleanupJob(
        businessPartnerService,
        paymentService,
        orderService,
        offboardingService,
        auditSupport,
        new UnprovisionedPartnerCleanupJobProperties(Duration.ofHours(1), Duration.ofDays(7))
    );

    private final UUID partnerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(auditSupport.getCurrentAuditTrigger()).thenReturn(SYSTEM_TRIGGER);
        when(businessPartnerService.findUnprovisionedBefore(any())).thenReturn(List.of(partnerId));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void candidatesAreThePartnersCreatedBeforeTheGracePeriod() {
        // GIVEN a grace period of seven days
        var before = Instant.now().minus(Duration.ofDays(7));

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN it asks for the partners created before now minus the grace period
        var cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(businessPartnerService).findUnprovisionedBefore(cutoff.capture());
        assertThat(cutoff.getValue()).isBetween(before, Instant.now().minus(Duration.ofDays(7)));
    }

    @Test
    void abandonedPartnerIsRemovedAsTheSystem() {
        // GIVEN an abandoned partner
        var authenticationDuringRemoval = new AtomicReference<Authentication>();
        doAnswer(invocation -> {
            authenticationDuringRemoval.set(SecurityContextHolder.getContext().getAuthentication());
            return null;
        })
            .when(offboardingService)
            .hardDeleteBusinessPartner(partnerId, SYSTEM_TRIGGER);

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the partner is removed as the system user
        verify(offboardingService).hardDeleteBusinessPartner(partnerId, SYSTEM_TRIGGER);
        assertThat(authenticationDuringRemoval.get()).isInstanceOf(SystemUserAuthentication.class);
    }

    @Test
    void partnerWithAPendingOrSucceededPaymentIsKept() {
        // GIVEN the payment module reports a pending or succeeded payment
        when(paymentService.hasPendingOrSucceededPayment(partnerId)).thenReturn(true);

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the partner is kept
        verify(offboardingService, never()).hardDeleteBusinessPartner(any(), any());
    }

    @Test
    void partnerWithASettledOrderIsKept() {
        // GIVEN the order module reports a settled order
        when(orderService.hasSettledOrder(partnerId)).thenReturn(true);

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the partner is kept
        verify(offboardingService, never()).hardDeleteBusinessPartner(any(), any());
    }

    @Test
    void aFailureIsLoggedAndTheNextPartnerIsStillRemoved() {
        // GIVEN two candidates, and removing the first one fails
        var nextPartnerId = UUID.randomUUID();
        when(businessPartnerService.findUnprovisionedBefore(any())).thenReturn(List.of(partnerId, nextPartnerId));
        doAnswer(invocation -> {
            throw new IllegalStateException("PAMS unavailable");
        })
            .when(offboardingService)
            .hardDeleteBusinessPartner(partnerId, SYSTEM_TRIGGER);

        // WHEN the job runs
        job.removeUnprovisionedPartners();

        // THEN the second one is still removed
        verify(offboardingService).hardDeleteBusinessPartner(nextPartnerId, SYSTEM_TRIGGER);
    }
}
