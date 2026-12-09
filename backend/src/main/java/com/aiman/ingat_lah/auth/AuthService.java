package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.user.UserResponse;

public interface AuthService {

    UserResponse register(RegisterRequest request);

    LoginResult login(LoginRequest request);

    /** Swaps a refresh token for a new access token and a new refresh token. */
    LoginResult refresh(String refreshToken);

    /** Revokes the refresh token's session. A missing or unknown token is not an error. */
    void logout(String refreshToken);
}
