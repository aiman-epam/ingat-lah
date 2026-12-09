package com.aiman.ingat_lah.auth;

/** {@code expiresIn} is in seconds, as in OAuth2 token responses. */
public record AuthResponse(String accessToken, String tokenType, long expiresIn) {
}
