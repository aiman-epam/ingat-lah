package com.aiman.ingat_lah.common.exception;

/** Mapped to 400 Bad Request by {@link GlobalExceptionHandler}. */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
