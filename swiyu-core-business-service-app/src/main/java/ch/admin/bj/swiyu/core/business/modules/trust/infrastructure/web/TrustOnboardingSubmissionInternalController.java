package ch.admin.bj.swiyu.core.business.modules.trust.infrastructure.web;

import ch.admin.bj.swiyu.core.business.common.security.AuthSupport;
import ch.admin.bj.swiyu.core.business.common.security.RequireActiveBusinessPartner;
import ch.admin.bj.swiyu.core.business.common.security.RequireActiveBusinessPartnerValidator;
import ch.admin.bj.swiyu.core.business.modules.trust.api.*;
import ch.admin.bj.swiyu.core.business.modules.trust.service.onboarding.TrustOnboardingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springdoc.core.annotations.ParameterObject;
import org.springdoc.core.converters.models.PageableAsQueryParam;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.data.web.SortDefault;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RequiredArgsConstructor
@RestController
@Tag(name = "TrustOnboardingSubmission", description = "TrustOnboardingSubmission API")
@RequestMapping("/api/v1/internal/trust/trust-onboarding-submission")
public class TrustOnboardingSubmissionInternalController {

    private final TrustOnboardingService trustOnboardingService;
    private final AuthSupport authSupport;
    private final RequireActiveBusinessPartnerValidator requireActiveBusinessPartnerValidator;

    @PostMapping
    @RequireActiveBusinessPartner("#submission.partnerId()")
    @PreAuthorize("hasRoleForPartner('trustonboardingsubmission','write', #submission.partnerId().toString())")
    @ApiResponse(responseCode = "200", description = "Success")
    @ApiResponse(
        responseCode = "400",
        description = "Business validation failed. Possible error codes: DATA_INVALID.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "403",
        description = "Not authorized. Possible error codes: RESOURCE_FORBIDDEN.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    public TrustOnboardingSubmissionDto createOnboardingSubmission(
        @Valid @RequestBody TrustOnboardingSubmissionRequestDto submission
    ) {
        return trustOnboardingService.createTrustOnboardingSubmission(submission);
    }

    @PreAuthorize("hasRole('trustonboardingsubmission','read')")
    @GetMapping
    @Operation(summary = "Get all TrustOnboardingSubmissions for partner.")
    @PageableAsQueryParam
    @SuppressWarnings("java:S1192") // ignore string literal duplication issue for auth checks
    public PagedModel<TrustOnboardingSubmissionListItemDto> getTrustOnboardings(
        @Valid @ParameterObject TrustOnboardingSubmissionFilterDto filter,
        @SortDefault(sort = "updatedAt", direction = Sort.Direction.DESC) @Parameter(
            hidden = true
        ) final Pageable pageable
    ) {
        var authorizedFilter = filter.of(
            authSupport.resolveAuthorizedPartnerIds("trustonboardingsubmission", "read", filter.businessPartnerIds())
        );
        return new PagedModel<>(trustOnboardingService.getAllTrustOnboardings(authorizedFilter, pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('trustonboardingsubmission','read')")
    @PostAuthorize("hasRoleForPartner('trustonboardingsubmission','read', returnObject.partnerId().toString())")
    @Operation(summary = "Get specific TrustOnboardingSubmission by ID")
    public TrustOnboardingSubmissionDto getTrustOnboardingSubmission(@PathVariable @Valid UUID id) {
        return trustOnboardingService.getTrustOnboardingSubmission(id);
    }

    @PreAuthorize("hasRoleForPartner('trustonboardingsubmission','write', #submission.partnerId().toString())")
    @PutMapping("/{id}")
    @Operation(summary = "Update")
    @ApiResponse(responseCode = "200", description = "Success")
    @ApiResponse(
        responseCode = "400",
        description = "Business validation failed. Possible error codes: DATA_INVALID.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "403",
        description = "Not authorized. Possible error codes: RESOURCE_FORBIDDEN.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "404",
        description = "Submission not found. Possible error codes: RESOURCE_NOT_FOUND.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    public TrustOnboardingSubmissionDto updateTrustOnboardingSubmission(
        @PathVariable @Valid UUID id,
        @Valid @RequestBody TrustOnboardingSubmissionRequestDto submission
    ) {
        var partnerId = validateWritePermission(id);
        requireActiveBusinessPartnerValidator.validateIsActive(partnerId);
        return trustOnboardingService.updateTrustOnboardingSubmission(id, submission);
    }

    /**
     * Legacy: submits a trust onboarding submission without an order.
     *
     * @deprecated the first submission is sent when its order is settled, a resubmission uses {@link #resubmit}
     */
    @PreAuthorize("hasRole('trustonboardingsubmission','write')")
    @PostMapping("/{id}/submit")
    @ApiResponse(responseCode = "200", description = "Success")
    @ApiResponse(
        responseCode = "400",
        description = "Business validation failed. Possible error codes: DATA_INVALID.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "403",
        description = "Not authorized. Possible error codes: RESOURCE_FORBIDDEN.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "404",
        description = "Submission not found. Possible error codes: RESOURCE_NOT_FOUND.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "409",
        description = "Concurrent update detected. Possible error codes: DATA_INVALID.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @Operation(
        summary = "Submit a trust onboarding submission.",
        description = "Deprecated: the first submission is sent when its order is settled; resubmit after an " +
            "information request with POST /api/v1/internal/trust/trust-onboarding-submission/{id}/resubmit.",
        deprecated = true
    )
    @Deprecated(since = "4.28.1", forRemoval = true)
    @SuppressWarnings("java:S1133") // tracked for removal in EID-7408, together with its service method
    public void submit(@PathVariable @Valid UUID id, @Valid @RequestBody TrustOnboardingSubmitRequestDto submission) {
        var partnerId = validateWritePermission(id);
        requireActiveBusinessPartnerValidator.validateIsActive(partnerId);
        trustOnboardingService.submit(id, submission);
    }

    @PreAuthorize("hasRole('trustonboardingsubmission','write')")
    @PostMapping("/{id}/resubmit")
    @Operation(
        summary = "Resubmit a trust onboarding submission after an information request.",
        description = "Sends the same submission again without a new order or payment. A submission that was never " +
            "submitted is refused with SUBMISSION_NOT_A_RESUBMISSION."
    )
    @ApiResponse(responseCode = "200", description = "Success")
    @ApiResponse(
        responseCode = "400",
        description = "Business validation failed. Possible error codes: DATA_INVALID, SUBMISSION_NOT_A_RESUBMISSION.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "403",
        description = "Not authorized. Possible error codes: RESOURCE_FORBIDDEN.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "404",
        description = "Submission not found. Possible error codes: RESOURCE_NOT_FOUND.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "409",
        description = "Concurrent update detected. Possible error codes: DATA_INVALID.",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto.class)
        )
    )
    public void resubmit(@PathVariable @Valid UUID id, @Valid @RequestBody TrustOnboardingSubmitRequestDto submission) {
        var partnerId = validateWritePermission(id);
        requireActiveBusinessPartnerValidator.validateIsActive(partnerId);
        trustOnboardingService.resubmit(id, submission);
    }

    @SuppressWarnings("java:S1192") // ignore string literal duplication issue for auth checks
    /** Returns the partner of the submission, so the caller can apply the active-partner guard. */
    private UUID validateWritePermission(UUID trustOnboardingSubmissionId) throws AccessDeniedException {
        var partnerId = trustOnboardingService.getTrustOnboardingSubmission(trustOnboardingSubmissionId).partnerId();
        authSupport.validateHasRoleForPartner("trustonboardingsubmission", "write", partnerId);
        return partnerId;
    }
}
