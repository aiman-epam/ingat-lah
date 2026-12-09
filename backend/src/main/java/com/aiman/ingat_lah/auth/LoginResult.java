package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.security.AuthTokens;
import com.aiman.ingat_lah.user.UserResponse;

import java.time.Duration;

/**
 * Service-layer result of a login or a refresh. The controller turns the tokens into cookies;
 * they never go in a response body.
 */
public record LoginResult(
        String accessToken,
        Duration accessTokenExpiresIn,
        String refreshToken,
        Duration refreshTokenExpiresIn,
        UserResponse user
) implements AuthTokens {

    /** Keep the tokens out of logs. */
    @Override
    public String toString() {
        return "LoginResult[user=" + user + ", accessTokenExpiresIn=" + accessTokenExpiresIn + "]";
    }
}
