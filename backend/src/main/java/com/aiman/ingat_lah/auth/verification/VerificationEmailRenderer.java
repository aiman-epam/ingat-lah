package com.aiman.ingat_lah.auth.verification;

import com.aiman.ingat_lah.mail.MailTemplates;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * The one place that builds a verification email, so every one has the same wording and look: the content block is
 * {@code resources/mail/verify.html} inside the shared {@code layout.html} (see {@link MailTemplates}). The name is
 * typed by the user, so it is HTML-escaped by the template. The link is built by the caller and is a URL we made.
 */
@Component
@RequiredArgsConstructor
public class VerificationEmailRenderer {

    static final String SUBJECT = "Confirm your email for Ingat-lah";

    private final MailTemplates templates;

    public VerificationEmail render(String name, String link, long hoursValid) {
        String text = "Hi " + name + ",\n\nConfirm your email to start using Ingat-lah:\n" + link
                + "\n\nThe link works once and expires in " + hoursValid + " hours.\n\n-- Ingat-lah";
        String html = templates.render("verify", Map.of(
                "pageTitle", SUBJECT,
                "heading", "Confirm your email",
                "footer", "You got this because this address was used to sign up for Ingat-lah. If it was not you, ignore this email.",
                "name", name,
                "link", link,
                "hours", String.valueOf(hoursValid)));
        return new VerificationEmail(SUBJECT, text, html);
    }
}
