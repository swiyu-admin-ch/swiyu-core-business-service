package ch.admin.bj.swiyu.core.business.modules.identifier.exceptions;

import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessExceptionErrorCode;
import ch.admin.bj.swiyu.core.business.common.exceptions.ObjectCountLimitApiException;

/** The partner has reached the limit for creating identifier entries. */
public class DidLimitExceededException extends ObjectCountLimitApiException {

    public DidLimitExceededException(String objectType, long count) {
        super(objectType, count);
    }

    @Override
    public BusinessExceptionErrorCode getErrorCode() {
        return BusinessExceptionErrorCode.DID_LIMIT_EXCEEDED;
    }
}
