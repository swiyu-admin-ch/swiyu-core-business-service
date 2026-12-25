package ch.admin.bj.swiyu.core.business.modules.jobs.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the job that removes partners which never finished their registration.
 *
 * @param interval    how often the job runs
 * @param gracePeriod how long after its creation an unprovisioned partner is kept
 */
@Validated
@ConfigurationProperties(prefix = "app.jobs.unprovisioned-partner-cleanup")
public record UnprovisionedPartnerCleanupJobProperties(
    @NotNull @DurationMin(seconds = 1) Duration interval,
    @NotNull Duration gracePeriod
) {}
