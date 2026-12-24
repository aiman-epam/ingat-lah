package com.aiman.ingat_lah.common.exception;

import java.time.Duration;

/** Mapped to 429 Too Many Requests, with a {@code Retry-After} header, by {@link GlobalExceptionHandler}. */
public class TooManyRequestsException extends RuntimeException {

    private final Duration retryAfter;

    public TooManyRequestsException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
