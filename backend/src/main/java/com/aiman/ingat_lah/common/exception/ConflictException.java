package com.aiman.ingat_lah.common.exception;

/** Mapped to 409 Conflict by {@link GlobalExceptionHandler}. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
