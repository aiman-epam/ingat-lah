package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.user.UserResponse;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Body of login and refresh responses. The tokens are only in HttpOnly cookies, so the SPA gets the user
 * and the access token's expiry here instead (e.g. to refresh shortly before it runs out).
 *
 * @param expiresIn seconds until the access token expires
 */
public record LoginResponse(UserResponse user, @Schema(example = "900") long expiresIn) {
}
