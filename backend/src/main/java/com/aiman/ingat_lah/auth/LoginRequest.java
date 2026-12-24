package com.aiman.ingat_lah.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @Schema(example = "aiman@example.com") @NotBlank @Email @Size(max = 255) String email,
        @Schema(example = "a-long-password-1") @NotBlank @Size(max = 72) String password
) {

    /** Keep the password out of logs. */
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + "]";
    }
}
