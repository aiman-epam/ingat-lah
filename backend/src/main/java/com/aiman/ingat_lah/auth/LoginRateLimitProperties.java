package com.aiman.ingat_lah.auth;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param attempts     logins allowed per email in one window. Every attempt counts, until one succeeds.
 * @param window       after this long without a refill, the email gets all its attempts back
 * @param maxCacheSize how many emails are tracked at once. The oldest are dropped above this, so memory stays bounded
 */
@Validated
@ConfigurationProperties(prefix = "app.login-rate-limit")
public record LoginRateLimitProperties(
        @Min(1) int attempts,
        @NotNull Duration window,
        @Min(1) long maxCacheSize
) {
}
