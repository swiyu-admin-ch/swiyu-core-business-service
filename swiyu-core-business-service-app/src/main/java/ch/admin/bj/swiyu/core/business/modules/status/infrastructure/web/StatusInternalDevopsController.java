package ch.admin.bj.swiyu.core.business.modules.status.infrastructure.web;

import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryDto;
import ch.admin.bj.swiyu.core.business.modules.status.service.StatusListEntryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = { "/api/v1/internal/devops/status" })
@RequiredArgsConstructor
@Tag(name = "DevOps", description = "Manual triggers for devops status list management")
class StatusInternalDevopsController {

    private final StatusListEntryService statusListEntryService;

    @DeleteMapping(value = "/delete-all-by/business-partner/{businessPartnerId}")
    @PreAuthorize("hasRoleForAllPartners('status', 'delete')")
    @Operation(summary = "Delete all status lists of a business partner which are unused and created before a date")
    public List<StatusListEntryDto> deleteUnusedStatusListByBusinessPartner(
        @PathVariable @Parameter(
            description = "The business partner id to delete status lists for."
        ) @Valid UUID businessPartnerId,
        @Parameter(example = "2026-12-16T00:00:00Z") @Valid Instant createdAtMustBeBefore
    ) {
        return statusListEntryService.deleteAllUnusedStatusListOfBusinessPartnerBefore(
            businessPartnerId,
            createdAtMustBeBefore
        );
    }
}
