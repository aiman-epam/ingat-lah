package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.auth.verification.VerificationEmail;
import com.aiman.ingat_lah.auth.verification.VerificationEmailRenderer;
import com.aiman.ingat_lah.mail.MailTemplates;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VerificationEmailRendererTest {

    private final VerificationEmailRenderer renderer = new VerificationEmailRenderer(new MailTemplates());

    @Test
    void everyEmailHasTheSameStructure_withTheLinkInBothParts() {
        VerificationEmail email = renderer.render("Fahmi", "https://app.example/verify#abc_123", 24);

        assertThat(email.subject()).isEqualTo("Confirm your email for Ingat-lah");
        assertThat(email.html()).contains("Confirm your email", "Hi Fahmi,", "Verify my email",
                "href=\"https://app.example/verify#abc_123\"", "expires in 24 hours", "If it was not you, ignore this email");
        assertThat(email.text()).contains("Hi Fahmi,", "https://app.example/verify#abc_123", "expires in 24 hours");
    }

    @Test
    void aNameWithMarkup_isEscaped_soItStaysText() {
        VerificationEmail email = renderer.render("<script>alert(1)</script>", "https://app.example/verify#abc", 24);

        assertThat(email.html()).doesNotContain("<script>").contains("&lt;script&gt;alert(1)&lt;/script&gt;");
    }
}
