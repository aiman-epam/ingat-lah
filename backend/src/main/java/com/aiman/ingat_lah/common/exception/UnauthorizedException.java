package com.aiman.ingat_lah.common.exception;

/** Mapped to 401 Unauthorized by {@link GlobalExceptionHandler}. E.g. a missing, expired or revoked refresh token. */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
