package ch.admin.bj.swiyu.core.business.common.exceptions;

/**
 * The business partner is not provisioned yet: until its base registration is provisioned it may only read, and order
 * and pay its base registration. Answered with {@code 403 Forbidden} by {@code RestExceptionHandler}.
 */
public class PartnerNotProvisionedException extends BusinessException {

    public PartnerNotProvisionedException(String message) {
        super(message);
    }

    @Override
    public BusinessExceptionErrorCode getErrorCode() {
        return BusinessExceptionErrorCode.PARTNER_NOT_PROVISIONED;
    }
}
