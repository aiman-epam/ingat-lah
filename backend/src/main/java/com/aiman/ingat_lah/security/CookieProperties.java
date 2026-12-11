package com.aiman.ingat_lah.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param secure send the auth and CSRF cookies over HTTPS only. Browsers treat {@code http://localhost}
 *               as secure, so {@code true} still works in local development.
 */
@ConfigurationProperties(prefix = "app.cookie")
public record CookieProperties(boolean secure) {
}
