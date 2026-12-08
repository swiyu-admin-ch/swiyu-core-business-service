package ch.admin.bj.swiyu.core.business.modules.order.api;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "OrderStatus", enumAsRef = true)
public enum OrderStatusDto {
    PAYMENT_REQUIRED,
    SETTLED,
    EXPIRED,
}
