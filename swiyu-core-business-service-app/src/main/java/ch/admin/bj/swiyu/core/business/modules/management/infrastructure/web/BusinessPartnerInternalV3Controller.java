package ch.admin.bj.swiyu.core.business.modules.management.infrastructure.web;

import ch.admin.bit.jeap.security.resource.token.JeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto;
import ch.admin.bj.swiyu.core.business.common.api.BusinessPartnerTypeDto;
import ch.admin.bj.swiyu.core.business.common.security.AuthSupport;
import ch.admin.bj.swiyu.core.business.modules.management.api.BusinessPartnerDto;
import ch.admin.bj.swiyu.core.business.modules.management.api.CreatePartnerDto;
import ch.admin.bj.swiyu.core.business.modules.management.service.BusinessPartnerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v3/internal/management/business-partners/")
@RequiredArgsConstructor
@Tag(name = "Business Partner V3", description = "Business Partner API")
class BusinessPartnerInternalV3Controller {

    private final BusinessPartnerService businessPartnerService;
    private final AuthSupport authSupport;

    @PreAuthorize("isAuthenticated()") // any user that is logged in can register an organization
    @PostMapping("")
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponse(responseCode = "201", description = "Created, not provisioned yet")
    @ApiResponse(
        responseCode = "400",
        description = "Business validation failed. Possible error codes: DATA_INVALID, BUSINESS_DATA_INTEGRITY_VIOLATION.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    @ApiResponse(responseCode = "401", description = "No Authentication token provided")
    @ApiResponse(
        responseCode = "403",
        description = "Not authorized. Possible error codes: RESOURCE_FORBIDDEN.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    @Operation(
        summary = "Create a new business partner controlled by the signed in user, not provisioned yet.",
        description = "Until its base registration is provisioned, the partner may only read its data and order and pay " +
            "its base registration; every other write is refused with PARTNER_NOT_PROVISIONED."
    )
    public BusinessPartnerDto createBusinessPartner(
        JeapAuthenticationToken token,
        @RequestBody @Valid CreatePartnerDto createPartnerDto
    ) {
        if (
            createPartnerDto.partnerType() == BusinessPartnerTypeDto.GOVERNMENTAL_INSTITUTION &&
            !authSupport.isGovernmentalAllowlistUser()
        ) {
            throw new AccessDeniedException("A governmental institution can only be created by governmental users.");
        }
        return businessPartnerService.createBusinessPartnerV3(
            createPartnerDto,
            token.getPreferredUsername().toUpperCase()
        );
    }
}
