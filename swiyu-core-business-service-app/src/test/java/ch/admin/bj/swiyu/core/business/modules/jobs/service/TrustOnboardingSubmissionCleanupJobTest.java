package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.admin.bj.swiyu.core.business.common.security.SystemUserAuthentication;
import ch.admin.bj.swiyu.core.business.modules.order.service.OrderService;
import ch.admin.bj.swiyu.core.business.modules.trust.service.onboarding.TrustOnboardingService;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

class TrustOnboardingSubmissionCleanupJobTest {

    private final TrustOnboardingService trustOnboardingService = mock(TrustOnboardingService.class);
    private final OrderService orderService = mock(OrderService.class);
    private final TrustOnboardingSubmissionCleanupJob job = new TrustOnboardingSubmissionCleanupJob(
        trustOnboardingService,
        orderService
    );

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void ordersOfTheSubmissionsTimedOutInThisRunExpireAfterThem() {
        // GIVEN a submission that timed out in this run
        var timedOut = List.of(UUID.randomUUID());
        when(trustOnboardingService.trustOnboardingSubmissionCheckForUnsubmittedTimeout()).thenReturn(timedOut);

        // WHEN the job runs
        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        // THEN the submissions time out first, then their orders expire
        var inOrder = inOrder(trustOnboardingService, orderService);
        inOrder.verify(trustOnboardingService).trustOnboardingSubmissionCheckForUnsubmittedTimeout();
        inOrder.verify(orderService).expireOrdersBySubmissionIds(timedOut);
    }

    @Test
    void submissionsAndOrdersExpireAsTheSystem() {
        // GIVEN a timed-out submission
        var authenticationDuringExpiry = new AtomicReference<Authentication>();
        when(trustOnboardingService.trustOnboardingSubmissionCheckForUnsubmittedTimeout()).thenReturn(
            List.of(UUID.randomUUID())
        );
        doAnswer(invocation -> {
            authenticationDuringExpiry.set(SecurityContextHolder.getContext().getAuthentication());
            return null;
        })
            .when(orderService)
            .expireOrdersBySubmissionIds(any());

        // WHEN the job runs
        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        // THEN the orders expire as the system user
        assertThat(authenticationDuringExpiry.get()).isInstanceOf(SystemUserAuthentication.class);
    }
}
