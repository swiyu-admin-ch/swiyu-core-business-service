package ch.admin.bj.swiyu.core.business.modules.order.api;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "ProductOfferPaymentRequirement")
public record ProductOfferPaymentRequirementDto(
    @Schema(
        description = "Whether a fee applies and the order has to be paid.",
        requiredMode = Schema.RequiredMode.REQUIRED
    )
    boolean required,
    @Schema(description = "Why nothing has to be paid. Only set when no payment is required.")
    PaymentNotRequiredReasonDto notRequiredReason
) {}
