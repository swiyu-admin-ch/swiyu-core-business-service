package ch.admin.bj.swiyu.core.business.modules.order.exceptions;

/** A reported payment cannot settle its order; the event needs manual follow-up in the error handling service. */
public class OrderNotSettleableException extends RuntimeException {

    public OrderNotSettleableException(String message) {
        super(message);
    }

    public OrderNotSettleableException(String message, Throwable cause) {
        super(message, cause);
    }
}
