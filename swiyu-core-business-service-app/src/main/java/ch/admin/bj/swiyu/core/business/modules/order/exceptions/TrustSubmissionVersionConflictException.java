package ch.admin.bj.swiyu.core.business.modules.order.exceptions;

import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceStateConflictException;

/**
 * The order refers to a version of the trust submission that is no longer current, so it would be placed on a state
 * the caller did not see. Answered with {@code 409 Conflict} by {@code RestExceptionHandler}.
 */
public class TrustSubmissionVersionConflictException extends ResourceStateConflictException {

    public TrustSubmissionVersionConflictException(String message) {
        super(message);
    }
}
