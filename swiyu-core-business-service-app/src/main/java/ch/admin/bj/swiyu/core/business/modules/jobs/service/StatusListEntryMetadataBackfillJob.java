package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import ch.admin.bj.swiyu.core.business.common.security.SystemUserAuthenticationSupport;
import ch.admin.bj.swiyu.core.business.modules.status.service.StatusListEntryService;
import io.micrometer.core.annotation.Timed;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
// OnPropertyCondition does not resolve placeholders, so the property name must be literal here.
@ConditionalOnBooleanProperty("app.jobs.backfill-status-list-entry-metadata.enabled")
public class StatusListEntryMetadataBackfillJob {

    private final StatusListEntryService statusListEntryService;

    @Timed
    @Scheduled(
        initialDelayString = "${app.jobs.backfill-status-list-entry-metadata.initial-delay}",
        fixedRateString = "${app.jobs.backfill-status-list-entry-metadata.interval}"
    )
    @SchedulerLock(name = "BackfillStatusListEntryMetadata")
    public void backfillStatusListEntryMetadata() {
        log.debug("Triggering job to backfill status list entry metadata.");
        var previousAuthentication = SecurityContextHolder.getContext().getAuthentication();
        try {
            SystemUserAuthenticationSupport.setSystemSecurityContext();
            var updated = 0;
            for (var id : statusListEntryService.findStatusRegistryEntryIdsMissingMetadata()) {
                try {
                    if (statusListEntryService.backfillStatusListEntryMetadata(id)) {
                        updated++;
                    }
                } catch (RuntimeException e) {
                    log.warn("Failed to backfill metadata for status list entry '{}': {}", id, e.getMessage(), e);
                }
            }
            if (updated > 0) {
                log.info("Backfilled metadata for {} status list entries.", updated);
            }
        } finally {
            SecurityContextHolder.getContext().setAuthentication(previousAuthentication);
        }
    }
}
