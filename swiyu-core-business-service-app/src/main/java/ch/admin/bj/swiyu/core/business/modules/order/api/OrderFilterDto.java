package ch.admin.bj.swiyu.core.business.modules.order.api;

import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.RequestParam;

@Schema(name = "OrderFilter")
public record OrderFilterDto(
    @RequestParam(required = false) List<ProductTypeDto> productTypes,
    @RequestParam(required = false) List<OrderStatusDto> statuses,
    @RequestParam(required = false) List<UUID> trustOnboardingSubmissionIds,
    @RequestParam(required = false)
    @Schema(
        description = "Only open orders: PAYMENT_REQUIRED, or SETTLED and not yet provisioned for base registration and additional DID.",
        defaultValue = "false"
    )
    Boolean openOnly
) {
    /** False when the parameter is missing; a primitive boolean cannot be bound from a missing request parameter. */
    public boolean isOpenOnly() {
        return Boolean.TRUE.equals(openOnly);
    }
}
