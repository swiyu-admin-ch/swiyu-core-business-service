package ch.admin.bj.swiyu.core.business.modules.order.api;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(
    name = "ProductNotAvailabilityReason",
    enumAsRef = true,
    description = "Why the product cannot be ordered now. The first rule that applies wins; ORDER_IN_PROGRESS is checked first."
)
public enum ProductNotAvailabilityReasonDto {
    PRODUCT_ALREADY_PROVISIONED,
    REGISTRATION_NOT_COMPLETED,
    OBJECT_COUNT_LIMIT_REACHED,
    ORDER_IN_PROGRESS,
    SUBMISSION_NOT_SUBMITTABLE,
}
