package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.user.UserResponse;

public interface AuthService {

    UserResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request);
}
