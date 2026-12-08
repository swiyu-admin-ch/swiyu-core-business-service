package ch.admin.bj.swiyu.core.business.modules.order.api;

import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

@Schema(name = "PlaceOrderRequest")
public record PlaceOrderRequestDto(
    @NotNull @Schema(description = "The product to order.") ProductTypeDto productType,
    @Schema(description = "The trust onboarding submission to order. Required for TRUST_REGISTRATION.")
    UUID trustOnboardingSubmissionId,
    @Schema(
        description = "The version of the submission the caller has seen. Required for TRUST_REGISTRATION; a stale version is refused."
    )
    Long trustOnboardingSubmissionVersion
) {}
