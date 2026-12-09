package com.aiman.ingat_lah.common.exception;

/** Mapped to 404 Not Found by {@link GlobalExceptionHandler}. */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
