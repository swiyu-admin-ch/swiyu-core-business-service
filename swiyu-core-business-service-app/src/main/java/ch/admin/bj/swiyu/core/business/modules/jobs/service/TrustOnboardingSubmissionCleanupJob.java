package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import ch.admin.bj.swiyu.core.business.common.security.SystemUserAuthenticationSupport;
import ch.admin.bj.swiyu.core.business.modules.order.service.OrderService;
import ch.admin.bj.swiyu.core.business.modules.trust.service.onboarding.TrustOnboardingService;
import io.micrometer.core.annotation.Timed;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class TrustOnboardingSubmissionCleanupJob {

    private final TrustOnboardingService trustOnboardingService;
    private final OrderService orderService;

    @Timed
    @Scheduled(initialDelay = 10_000, fixedRateString = "${app.jobs.trust-onboarding-submission-cleanup-interval}")
    @SchedulerLock(name = "TrustOnboardingSubmissionCleanupJob")
    public void triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout() {
        log.debug("Triggering job to check for unsubmitted TrustOnboardingSubmissions that have timed out.");
        // Saved with JPA auditing, which needs an authenticated user, so the job acts as the system user. Cleared at the
        // end, as the scheduler reuses its threads and the next job on this thread must not inherit it.
        SystemUserAuthenticationSupport.setSystemSecurityContext();
        try {
            var timedOutSubmissionIds = trustOnboardingService.trustOnboardingSubmissionCheckForUnsubmittedTimeout();
            // An unpaid order expires in the same run as its submission.
            orderService.expireOrdersBySubmissionIds(timedOutSubmissionIds);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
