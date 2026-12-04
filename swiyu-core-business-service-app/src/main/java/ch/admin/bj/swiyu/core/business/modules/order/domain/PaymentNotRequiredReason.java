package ch.admin.bj.swiyu.core.business.modules.order.domain;

/**
 * Why nothing has to be paid for an order. Only set on a free order.
 */
public enum PaymentNotRequiredReason {
    GOVERNMENTAL,
    PAYMENT_DISABLED,
    RENEWAL,
}
