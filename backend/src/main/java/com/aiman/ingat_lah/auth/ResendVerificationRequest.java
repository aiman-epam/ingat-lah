package com.aiman.ingat_lah.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResendVerificationRequest(
        @Schema(example = "aiman@example.com") @NotBlank @Email @Size(max = 255) String email
) {
}
