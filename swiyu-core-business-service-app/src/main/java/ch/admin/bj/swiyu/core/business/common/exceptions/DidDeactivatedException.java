package ch.admin.bj.swiyu.core.business.common.exceptions;

import jakarta.annotation.Nullable;

public class DidDeactivatedException extends RuntimeException {

    public DidDeactivatedException(String msg, @Nullable Throwable cause) {
        super(msg, cause);
    }
}
