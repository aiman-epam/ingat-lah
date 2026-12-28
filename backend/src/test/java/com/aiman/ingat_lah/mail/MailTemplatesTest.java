package com.aiman.ingat_lah.mail;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MailTemplatesTest {

    private final MailTemplates templates = new MailTemplates();

    private static Map<String, String> values(String name) {
        return Map.of("pageTitle", "T", "heading", "H", "footer", "F", "name", name, "title", "X", "priority", "High",
                "priorityColor", "#dc2626", "message", "<p>ok</p>");
    }

    @Test
    void theContentBlockSitsInsideTheSharedLayout() {
        String html = templates.render("reminder", values("Fahmi"));

        assertThat(html).contains("Ingat-lah", "<title>T</title>", ">H</div>", "Hi Fahmi,", "<p>ok</p>", "    F\n");
        assertThat(html.indexOf("Hi Fahmi")).isGreaterThan(html.indexOf(">H</div>")).isLessThan(html.indexOf("    F\n"));
    }

    @Test
    void aValueIsEscaped_andARawSlotIsNot() {
        String html = templates.render("reminder", values("<b>x</b> $1 \\"));

        assertThat(html).contains("Hi &lt;b&gt;x&lt;/b&gt; $1 \\,").contains("<p>ok</p>");
    }

    @Test
    void aMissingValue_orAMissingTemplate_isAnError() {
        assertThatThrownBy(() -> templates.render("reminder", Map.of("pageTitle", "T")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("No value for the mail slot");
        assertThatThrownBy(() -> templates.render("nope", values("a")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("No mail template");
    }
}
