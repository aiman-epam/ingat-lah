package com.aiman.ingat_lah.auth.refresh;

import com.aiman.ingat_lah.user.User;

/** The new raw token (for the cookie) and its owner (fully loaded, safe to use outside the transaction). */
public record RotatedRefreshToken(String rawToken, User user) {

    /** Keep the token out of logs. */
    @Override
    public String toString() {
        return "RotatedRefreshToken[user=" + user.getId() + "]";
    }
}
