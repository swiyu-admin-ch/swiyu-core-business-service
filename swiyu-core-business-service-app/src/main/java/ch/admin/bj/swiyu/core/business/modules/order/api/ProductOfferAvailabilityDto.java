package ch.admin.bj.swiyu.core.business.modules.order.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(name = "ProductOfferAvailability")
public record ProductOfferAvailabilityDto(
    @Schema(description = "Whether the product can be ordered now.", requiredMode = Schema.RequiredMode.REQUIRED)
    boolean available,
    @Schema(description = "Why the product cannot be ordered. Only set when it is not available.")
    ProductNotAvailabilityReasonDto notAvailableReason,
    @Schema(description = "The open order of this product to resume. Only set for ORDER_IN_PROGRESS.")
    UUID inProgressOrderId
) {}
