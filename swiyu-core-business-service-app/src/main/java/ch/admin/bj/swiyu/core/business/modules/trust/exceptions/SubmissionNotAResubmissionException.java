package ch.admin.bj.swiyu.core.business.modules.trust.exceptions;

import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessException;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessExceptionErrorCode;

/**
 * A trust submission that was never submitted cannot use the resubmit action: its first submission is sent when its
 * order is settled.
 */
public class SubmissionNotAResubmissionException extends BusinessException {

    public SubmissionNotAResubmissionException(String message) {
        super(message);
    }

    @Override
    public BusinessExceptionErrorCode getErrorCode() {
        return BusinessExceptionErrorCode.SUBMISSION_NOT_A_RESUBMISSION;
    }
}
