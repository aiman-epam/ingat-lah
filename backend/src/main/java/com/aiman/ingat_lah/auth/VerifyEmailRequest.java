package com.aiman.ingat_lah.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The token travels in the body, not the URL, so it stays out of access logs (like the team invite token). */
public record VerifyEmailRequest(
        @Schema(description = "The token from the link in the email, the part after `#`", example = "q7Zb1v3k8W0x2mYtN5cR9aLpHdUeJfGsOiT4yBnMwXA")
        @NotBlank @Size(max = 200) String token
) {

    /** The token is a secret. */
    @Override
    public String toString() {
        return "VerifyEmailRequest[]";
    }
}
