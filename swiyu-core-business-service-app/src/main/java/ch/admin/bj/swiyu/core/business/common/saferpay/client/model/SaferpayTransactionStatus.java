package ch.admin.bj.swiyu.core.business.common.saferpay.client.model;

/**
 * Saferpay transaction status constants.
 * See https://saferpay.github.io/jsonapi/#Payment_v1_PaymentPage_Assert
 */
public final class SaferpayTransactionStatus {

    private SaferpayTransactionStatus() {}

    public static final String AUTHORIZED = "AUTHORIZED";
    public static final String CAPTURED = "CAPTURED";
    /** Saferpay spells it with one L; there is no CANCELLED. */
    public static final String CANCELED = "CANCELED";
    public static final String FAILED = "FAILED";
    public static final String PENDING = "PENDING";
}
