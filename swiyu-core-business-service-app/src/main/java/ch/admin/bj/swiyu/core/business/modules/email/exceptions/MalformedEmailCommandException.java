package ch.admin.bj.swiyu.core.business.modules.email.exceptions;

/** An email command lacks data it needs to be sent; redelivering it cannot help. */
public class MalformedEmailCommandException extends RuntimeException {

    public MalformedEmailCommandException(String message) {
        super(message);
    }
}
