package com.aiman.ingat_lah.common.exception;

/** Mapped to 403 Forbidden by {@link GlobalExceptionHandler}. */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
