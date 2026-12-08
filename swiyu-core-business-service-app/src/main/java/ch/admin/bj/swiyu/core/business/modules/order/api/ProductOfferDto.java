package ch.admin.bj.swiyu.core.business.modules.order.api;

import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(
    name = "ProductOffer",
    description = "Whether the partner can order the product now and whether it has to be paid. Both are evaluated independently."
)
public record ProductOfferDto(
    @NotNull ProductTypeDto productType,
    @NotNull ProductOfferAvailabilityDto availability,
    @NotNull ProductOfferPaymentRequirementDto payment
) {}
