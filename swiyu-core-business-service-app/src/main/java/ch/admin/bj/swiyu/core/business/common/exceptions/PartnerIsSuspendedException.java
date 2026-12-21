package ch.admin.bj.swiyu.core.business.common.exceptions;

/**
 * Thrown when a suspended partner tries to perform a trust-relevant operation.
 */
public class PartnerIsSuspendedException extends BusinessException {

    public PartnerIsSuspendedException(String message) {
        super(message);
    }

    @Override
    public BusinessExceptionErrorCode getErrorCode() {
        return BusinessExceptionErrorCode.PARTNER_SUSPENDED;
    }
}
