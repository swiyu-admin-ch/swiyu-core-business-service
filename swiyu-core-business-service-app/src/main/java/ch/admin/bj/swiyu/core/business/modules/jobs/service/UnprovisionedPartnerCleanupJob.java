package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import ch.admin.bj.swiyu.core.business.common.audit.AuditSupport;
import ch.admin.bj.swiyu.core.business.common.security.SystemUserAuthenticationSupport;
import ch.admin.bj.swiyu.core.business.modules.jobs.config.UnprovisionedPartnerCleanupJobProperties;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import ch.admin.bj.swiyu.core.business.modules.offboarding.service.OffboardingService;
import ch.admin.bj.swiyu.core.business.modules.order.service.OrderService;
import ch.admin.bj.swiyu.core.business.modules.payment.service.PaymentService;
import io.micrometer.core.annotation.Timed;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Removes partners that never finished their registration once the grace period after their creation is over. A
 * partner with a settled order or a pending or succeeded payment is kept; the order and payment modules decide what
 * that means. An unpaid order counts as abandoned and is removed with the partner by the offboarding.
 *
 * <p>A run works in these steps:
 *
 * <ol>
 *   <li>It acts as the system user, because the offboarding saves and audits with JPA auditing. The removals are
 *       audited with the system component as their trigger.
 *   <li>It loads the IDs of the candidates from {@link BusinessPartnerService#findUnprovisionedBefore(Instant)}: not
 *       provisioned, created before now minus the grace period, and not locked against hard delete. A locked partner
 *       is left out, as removing it would fail on every run.
 *   <li>For each candidate it asks {@link PaymentService#hasPendingOrSucceededPayment(UUID)} and then
 *       {@link OrderService#hasSettledOrder(UUID)}. If either says yes, the partner is kept and the reason is logged.
 *       The job knows neither the payment nor the order states itself.
 *   <li>Otherwise it removes the partner with {@link OffboardingService#hardDeleteBusinessPartner}, which deletes the
 *       payments before the orders and the partner row last.
 *   <li>It logs how many candidates were found, removed and failed.
 * </ol>
 *
 * <p>The job itself is not transactional. Each partner is removed on its own, and every service of the offboarding
 * runs its own transaction. A failure is logged and the partner is tried again on the next run, because it is still a
 * candidate; the offboarding carries on where it stopped. Runs hourly by default
 * ({@code app.jobs.unprovisioned-partner-cleanup.interval}), on one pod at a time (ShedLock), and the first run waits
 * one interval after the start. Each run gets its own virtual thread, so the system user ends with the run.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UnprovisionedPartnerCleanupJob {

    private final BusinessPartnerService businessPartnerService;
    private final PaymentService paymentService;
    private final OrderService orderService;
    private final OffboardingService offboardingService;
    private final AuditSupport auditSupport;
    private final UnprovisionedPartnerCleanupJobProperties properties;

    @Timed
    @Scheduled(
        initialDelayString = "${app.jobs.unprovisioned-partner-cleanup.interval}",
        fixedRateString = "${app.jobs.unprovisioned-partner-cleanup.interval}"
    )
    @SchedulerLock(name = "UnprovisionedPartnerCleanupJob")
    public void removeUnprovisionedPartners() {
        log.debug("Triggering job to remove unprovisioned partners.");
        // The offboarding saves with JPA auditing, which needs an authenticated user, so the job acts as the system user.
        SystemUserAuthenticationSupport.setSystemSecurityContext();
        var trigger = auditSupport.getCurrentAuditTrigger();
        var candidates = businessPartnerService.findUnprovisionedBefore(Instant.now().minus(properties.gracePeriod()));
        var removed = 0;
        var failed = 0;
        for (var partnerId : candidates) {
            try {
                if (mayBeRemoved(partnerId)) {
                    offboardingService.hardDeleteBusinessPartner(partnerId, trigger);
                    removed++;
                }
            } catch (RuntimeException e) {
                // The partner stays a candidate, so the next run tries again.
                log.error("Removing unprovisioned business partner '{}' failed", partnerId, e);
                failed++;
            }
        }
        if (!candidates.isEmpty()) {
            log.info(
                "{} unprovisioned business partners found, {} removed, {} failed.",
                candidates.size(),
                removed,
                failed
            );
        }
    }

    private boolean mayBeRemoved(UUID partnerId) {
        if (paymentService.hasPendingOrSucceededPayment(partnerId)) {
            log.info("Keeping unprovisioned business partner '{}': it has a pending or succeeded payment", partnerId);
            return false;
        }
        if (orderService.hasSettledOrder(partnerId)) {
            log.info("Keeping unprovisioned business partner '{}': it has a settled order", partnerId);
            return false;
        }
        return true;
    }
}
