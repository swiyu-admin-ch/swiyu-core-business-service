package ch.admin.bj.swiyu.core.business.modules.trust.exceptions;

import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessException;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessExceptionErrorCode;

/**
 * The trust submission of a settled order cannot be submitted, e.g. because it timed out after the order was placed.
 * It is left as it is; the case needs a person.
 */
public class SubmissionNotSubmittableException extends BusinessException {

    public SubmissionNotSubmittableException(String message) {
        super(message);
    }

    @Override
    public BusinessExceptionErrorCode getErrorCode() {
        return BusinessExceptionErrorCode.SUBMISSION_NOT_SUBMITTABLE;
    }
}
