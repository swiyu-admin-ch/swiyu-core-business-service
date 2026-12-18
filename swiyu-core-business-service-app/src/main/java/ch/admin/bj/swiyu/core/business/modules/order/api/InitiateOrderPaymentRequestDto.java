package ch.admin.bj.swiyu.core.business.modules.order.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.net.URL;

@Schema(name = "InitiateOrderPaymentRequest")
public record InitiateOrderPaymentRequestDto(
    @NotNull
    @Schema(description = "Portal URL on an allowed origin. CBS appends the payment ID as the last path segment.")
    URL returnUrl
) {}
