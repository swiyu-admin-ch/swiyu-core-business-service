package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.admin.bj.swiyu.core.business.modules.order.service.OrderService;
import ch.admin.bj.swiyu.core.business.modules.trust.service.onboarding.TrustOnboardingService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

class TrustOnboardingSubmissionCleanupJobTest {

    private final TrustOnboardingService trustOnboardingService = mock(TrustOnboardingService.class);
    private final OrderService orderService = mock(OrderService.class);
    private final TrustOnboardingSubmissionCleanupJob job = new TrustOnboardingSubmissionCleanupJob(
        trustOnboardingService,
        orderService
    );

    @Test
    void ordersOfTheSubmissionsTimedOutInThisRunExpireAfterThem() {
        var timedOut = List.of(UUID.randomUUID());
        when(trustOnboardingService.trustOnboardingSubmissionCheckForUnsubmittedTimeout()).thenReturn(timedOut);

        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        var inOrder = inOrder(trustOnboardingService, orderService);
        inOrder.verify(trustOnboardingService).trustOnboardingSubmissionCheckForUnsubmittedTimeout();
        inOrder.verify(orderService).expireOrdersBySubmissionIds(timedOut);
    }

    @Test
    void theSystemUserContextIsClearedAfterTheRun() {
        job.triggerTrustOnboardingSubmissionCheckForUnsubmittedTimeout();

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
