package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.user.UserResponse;

/**
 * Login response body. The JWT is only in the HttpOnly cookie, so the SPA gets the user and the expiry here instead.
 *
 * @param expiresIn seconds until the session cookie expires
 */
public record LoginResponse(UserResponse user, long expiresIn) {
}
