package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import ch.admin.bj.swiyu.core.business.common.security.SystemUserAuthenticationSupport;
import ch.admin.bj.swiyu.core.business.modules.status.service.StatusListEntryService;
import io.micrometer.core.annotation.Timed;
import java.time.Instant;
import java.time.Period;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnBooleanProperty(value = "${app.jobs.cleanup-unused-status-lists.enabled}")
public class StatusListCleanupJob {

    private final StatusListEntryService statusListEntryService;

    @Value("${app.jobs.cleanup-unused-status-lists.delete-older-than}")
    private Period deleteOlderThan;

    @Timed
    @Scheduled(
        initialDelayString = "${app.jobs.cleanup-unused-status-lists.initial-delay}",
        fixedRateString = "${app.jobs.cleanup-unused-status-lists.interval}"
    )
    @SchedulerLock(name = "CleanupUnusedStatusLists")
    public void cleanupUnusedStatusLists() {
        log.debug("Triggering job to cleanup unused status lists.");
        var previousAuthentication = SecurityContextHolder.getContext().getAuthentication();
        try {
            SystemUserAuthenticationSupport.setSystemSecurityContext();
            var deleted = statusListEntryService.deleteAllUnusedStatusListBefore(Instant.now().minus(deleteOlderThan));
            if (!deleted.isEmpty()) {
                log.info(
                    "Identified {} unused status lists and deleted them. {}",
                    deleted.size(),
                    String.join(
                        ", ",
                        deleted
                            .stream()
                            .map(d -> d.id().toString())
                            .toList()
                    )
                );
            }
        } finally {
            SecurityContextHolder.getContext().setAuthentication(previousAuthentication);
        }
    }
}
