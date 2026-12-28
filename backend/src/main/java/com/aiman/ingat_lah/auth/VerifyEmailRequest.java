package com.aiman.ingat_lah.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The token and the password travel in the body, not the URL, so it stays out of access logs (like the team invite token). */
public record VerifyEmailRequest(
        @Schema(description = "The token from the link in the email, the part after `#`", example = "q7Zb1v3k8W0x2mYtN5cR9aLpHdUeJfGsOiT4yBnMwXA")
        @NotBlank @Size(max = 200) String token,
        @Schema(description = "The password the account was signed up with. A link mailed for someone else's sign-up fails here", example = "a-long-password-1")
        @NotBlank @Size(max = 72) String password
) {

    /** The token and the password are secrets. */
    @Override
    public String toString() {
        return "VerifyEmailRequest[]";
    }
}
