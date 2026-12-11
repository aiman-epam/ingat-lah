package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.user.UserResponse;

public interface AuthService {

    UserResponse register(RegisterRequest request);

    /**
     * @param previousRefreshToken the {@code refresh_token} cookie the browser sent, or null. Its session is revoked,
     *                             so logging in again (or as another user) does not leave the old session alive
     */
    LoginResult login(LoginRequest request, String previousRefreshToken);

    /** Swaps a refresh token for a new access token and a new refresh token. */
    LoginResult refresh(String refreshToken);

    /** Revokes the refresh token's session. A missing or unknown token is not an error. */
    void logout(String refreshToken);
}
