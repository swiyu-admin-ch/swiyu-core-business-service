package ch.admin.bj.swiyu.core.business.modules.order.api;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "PaymentNotRequiredReason", enumAsRef = true)
public enum PaymentNotRequiredReasonDto {
    GOVERNMENTAL,
    PAYMENT_DISABLED,
    RENEWAL,
}
