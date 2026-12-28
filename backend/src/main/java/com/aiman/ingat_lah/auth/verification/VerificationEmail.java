package com.aiman.ingat_lah.auth.verification;

/** One verification email, ready to send: the subject, the plain text part and the HTML part. */
public record VerificationEmail(String subject, String text, String html) {
}
