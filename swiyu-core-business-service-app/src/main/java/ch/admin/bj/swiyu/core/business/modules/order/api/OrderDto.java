package ch.admin.bj.swiyu.core.business.modules.order.api;

import ch.admin.bj.swiyu.core.business.common.api.ListItemDto;
import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

@Schema(name = "Order")
public record OrderDto(
    @NotNull UUID id,
    @NotNull @Schema(description = "Id of the business partner that ordered.") UUID businessPartnerId,
    @NotNull ProductTypeDto productType,
    @NotNull OrderStatusDto status,
    @Schema(description = "Why nothing has to be paid. Only set on a free order.")
    PaymentNotRequiredReasonDto paymentNotRequiredReason,
    @Schema(description = "The trust onboarding submission the order is for. Only set for TRUST_REGISTRATION.")
    UUID trustOnboardingSubmissionId,
    @NotNull @Schema(description = "Whether the order was settled by a successful payment.") Boolean paid,
    @Schema(description = "When the order expired. Only set for EXPIRED.") Instant expiredAt,
    @Schema(description = "When all effects of the order were done.") Instant provisionedAt,
    @NotNull Instant createdAt,
    @NotNull Instant updatedAt
) implements ListItemDto {}
