package ch.admin.bj.swiyu.core.business.modules.payment.exceptions;

import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessException;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessExceptionErrorCode;

/**
 * The payment functionality (app.functionality.payment-enabled) is disabled on this stage.
 */
public class PaymentDisabledException extends BusinessException {

    public PaymentDisabledException() {
        this("Payment feature is disabled.");
    }

    public PaymentDisabledException(String message) {
        super(message);
    }

    @Override
    public BusinessExceptionErrorCode getErrorCode() {
        return BusinessExceptionErrorCode.PAYMENT_DISABLED;
    }
}
