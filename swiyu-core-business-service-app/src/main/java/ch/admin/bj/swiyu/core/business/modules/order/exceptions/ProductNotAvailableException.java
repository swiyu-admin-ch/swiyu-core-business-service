package ch.admin.bj.swiyu.core.business.modules.order.exceptions;

import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessExceptionErrorCode;
import ch.admin.bj.swiyu.core.business.common.exceptions.ResourceStateConflictException;

/**
 * The product cannot be ordered now, e.g. because an order of it is already in progress. Answered with
 * {@code 409 Conflict} by {@code RestExceptionHandler}; the message names the reason.
 */
public class ProductNotAvailableException extends ResourceStateConflictException {

    public ProductNotAvailableException(String message) {
        super(message);
    }

    public ProductNotAvailableException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public BusinessExceptionErrorCode getErrorCode() {
        return BusinessExceptionErrorCode.PRODUCT_NOT_AVAILABLE;
    }
}
