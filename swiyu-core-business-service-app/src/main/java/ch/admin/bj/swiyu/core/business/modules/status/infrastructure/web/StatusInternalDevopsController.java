package ch.admin.bj.swiyu.core.business.modules.status.infrastructure.web;

import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceNotFoundException;
import ch.admin.bj.swiyu.core.business.common.features.FeaturesProperties;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryDto;
import ch.admin.bj.swiyu.core.business.modules.status.api.StatusListEntryMetadataDto;
import ch.admin.bj.swiyu.core.business.modules.status.service.StatusListEntryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.converters.models.PageableAsQueryParam;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = { "/api/v1/internal/devops/status" })
@RequiredArgsConstructor
@Tag(name = "DevOps", description = "Manual triggers for devops status list management")
class StatusInternalDevopsController {

    private final StatusListEntryService statusListEntryService;
    private final FeaturesProperties featuresProperties;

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

    @GetMapping(value = "/status-list-entries")
    @PreAuthorize("hasRoleForAllPartners('status', 'read')")
    @Operation(
        summary = "Get a page of status list metadata from management and status registry",
        description = "Returns a page of status list entries with their management metadata and, if present, their " +
            "status list registry metadata. Entries without a status list registry entry have null registry " +
            "metadata."
    )
    @PageableAsQueryParam
    public PagedModel<StatusListEntryMetadataDto> getPagedStatusListEntryMetadata(
        @SortDefault(sort = "createdAt", direction = Sort.Direction.DESC) @Parameter(
            hidden = true
        ) final Pageable pageable
    ) {
        return new PagedModel<>(statusListEntryService.getPagedStatusListEntryMetadata(pageable));
    }

    @GetMapping(value = "/status-list-entries/{statusRegistryEntryId}")
    @PreAuthorize("hasRoleForAllPartners('status', 'read')")
    @Operation(
        summary = "Get status list metadata from management and status registry",
        description = "Returns the management metadata of a status list entry and, if present, its status list " +
            "registry metadata. Returns 404 if no management status list entry exists for the id; the registry " +
            "metadata is null if no status list registry entry exists."
    )
    public StatusListEntryMetadataDto getStatusListEntryMetadata(
        @PathVariable @Parameter(
            description = "The status registry entry id of the status list."
        ) @Valid UUID statusRegistryEntryId
    ) {
        return statusListEntryService.getStatusListEntryMetadata(statusRegistryEntryId);
    }

    @DeleteMapping(value = "/status-list-entries/{statusRegistryEntryId}")
    @PreAuthorize("hasRoleForAllPartners('status', 'delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
        summary = "Hard delete a status list",
        description = "Permanently deletes the status list entry and its status list from the status registry. " +
            "Uploaded or in-use status lists are hard deleted too (no upload count guard). Idempotent: deleting " +
            "an unknown entry succeeds with 204. Deletes nothing and returns 404 unless " +
            "FEATURE_DEVOPS_STATUSLIST_DELETE is enabled."
    )
    public void hardDeleteStatusListEntry(
        @PathVariable @Parameter(
            description = "The status registry entry id of the status list to delete."
        ) @Valid UUID statusRegistryEntryId
    ) {
        if (Boolean.FALSE.equals(featuresProperties.getDevopsStatusListDelete())) {
            throw new ResourceNotFoundException("Status list deletion is disabled.");
        }
        statusListEntryService.hardDeleteStatusListEntry(statusRegistryEntryId);
    }
}
