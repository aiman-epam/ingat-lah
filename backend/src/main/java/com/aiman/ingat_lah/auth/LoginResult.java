package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.user.UserResponse;

import java.time.Duration;

/** Service-layer result of a login. The controller turns the token into a cookie; it never goes in a response body. */
public record LoginResult(String accessToken, Duration expiresIn, UserResponse user) {

    /** Keep the token out of logs. */
    @Override
    public String toString() {
        return "LoginResult[user=" + user + ", expiresIn=" + expiresIn + "]";
    }
}
