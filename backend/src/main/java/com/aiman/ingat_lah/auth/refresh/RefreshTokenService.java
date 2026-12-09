package com.aiman.ingat_lah.auth.refresh;

import com.aiman.ingat_lah.user.User;

import java.time.Duration;

public interface RefreshTokenService {

    /** Starts a new family (a new login) and returns the raw token. */
    String issue(User user);

    /**
     * Replaces a valid token with a new one in the same family.
     *
     * @throws com.aiman.ingat_lah.common.exception.UnauthorizedException if the token is unknown, expired or revoked.
     *         Presenting an already rotated token outside the grace window also revokes its whole family.
     */
    RotatedRefreshToken rotate(String rawToken);

    /** Logout: revokes the token's whole family. Unknown tokens are ignored. */
    void revoke(String rawToken);

    /** Deletes tokens that have expired. They can no longer be used, and reuse detection no longer needs them. */
    int purgeExpired();

    Duration expiration();
}
