package com.aiman.ingat_lah.auth;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param attempts     logins allowed per email in one window. Every attempt counts, until one succeeds.
 * @param ipAttempts   logins, and registrations, allowed per client address in one window, counted apart. Much higher
 *                     than {@code attempts}, because one address can be a whole office. A successful login gives back one attempt.
 * @param window       after this long without a refill, the email gets all its attempts back
 * @param maxCacheSize how many emails, and how many addresses, are tracked at once. The oldest are dropped above this, so memory stays bounded
 */
@Validated
@ConfigurationProperties(prefix = "app.login-rate-limit")
public record LoginRateLimitProperties(
        @Min(1) int attempts,
        @Min(1) int ipAttempts,
        @NotNull Duration window,
        @Min(1) long maxCacheSize
) {
}
