package com.aiman.ingat_lah.auth.verification;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param ttl            how long a link works
 * @param resendCooldown no new link is sent to a user within this time of the last one, so nobody can use register or
 *                       resend to fill a stranger's inbox
 * @param maxMails       the most verification mails sent to one address in {@code mailWindow}. When it is reached, a
 *                       sign-up for that address changes nothing: not the password, not the link
 * @param mailWindow     the time the count of {@code maxMails} is kept for
 * @param frontendUrl    where the app is served, for the link in the email: {@code <frontendUrl>/verify#<token>}
 */
@Validated
@ConfigurationProperties(prefix = "app.email-verification")
public record EmailVerificationProperties(@NotNull Duration ttl, @NotNull Duration resendCooldown,
                                          @Positive int maxMails, @NotNull Duration mailWindow,
                                          @NotBlank String frontendUrl) {
}
