package com.aiman.ingat_lah.auth.refresh;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param expiration lifetime of each refresh token. Every refresh issues a new one, so an active user stays logged in.
 * @param reuseGrace how long a just-rotated token is still accepted, so two tabs refreshing at the same moment
 *                   don't look like token theft
 */
@Validated
@ConfigurationProperties(prefix = "app.refresh-token")
public record RefreshTokenProperties(
        @NotNull Duration expiration,
        @NotNull Duration reuseGrace
) {
}
