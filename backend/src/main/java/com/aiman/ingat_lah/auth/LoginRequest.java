package com.aiman.ingat_lah.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank @Email String email,
        @NotBlank @Size(max = 72) String password
) {

    /** Keep the password out of logs. */
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + "]";
    }
}
