package com.aiman.ingat_lah.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @Schema(example = "aiman@example.com") @NotBlank @Email @Size(max = 255) String email,
        // 72 is BCrypt's input limit.
        @Schema(description = "8 to 72 bytes", example = "a-long-password-1") @NotBlank @Size(min = 8, max = 72) String password,
        @Schema(example = "Aiman Razak") @NotBlank @Size(max = 100) String fullName
) {

    /** Keep the password out of logs. */
    @Override
    public String toString() {
        return "RegisterRequest[email=" + email + ", fullName=" + fullName + "]";
    }
}
