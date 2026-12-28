package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.user.UserResponse;

public interface AuthService {

    /**
     * Gives the same answer (nothing, then 202 from the controller) whether the email is free, waiting to be verified
     * or taken, and takes about the same time. A free email gets a new account and a verification link. A waiting one
     * gets the new name and password, and a new link. A verified one gets nothing: the owner is not emailed by a
     * stranger's sign-up.
     */
    void register(RegisterRequest request);

    /** Sends a new verification link to an account that is not verified. Does nothing, quietly, for any other email. */
    void resendVerification(String email);

    /** Uses a verification link. A link that is unknown, expired or used, or a password that is not the account's, is a 404, all the same. */
    void verifyEmail(String token, String password);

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
