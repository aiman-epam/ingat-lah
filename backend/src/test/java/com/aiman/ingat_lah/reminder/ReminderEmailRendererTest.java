package com.aiman.ingat_lah.reminder;

import com.aiman.ingat_lah.task.TaskPriority;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReminderEmailRendererTest {

    private final ReminderEmailRenderer renderer = new ReminderEmailRenderer(new com.aiman.ingat_lah.mail.MailTemplates());

    @Test
    void theHtmlShowsTheHeading_theTask_andAPriorityColour_andTheTextHasTheSameFacts() {
        ReminderEmail email = renderer.render("Fahmi", "Pay the rent", TaskPriority.HIGH,
                new ReminderMessage("Rent o'clock", "First paragraph.\n\nSecond paragraph."));

        assertThat(email.html()).contains("Due today", "Hi Fahmi,", "Pay the rent", "High priority", "#dc2626")
                .contains(">First paragraph.</p>", ">Second paragraph.</p>");
        assertThat(email.text()).contains("Hi Fahmi,", "First paragraph.", "Task: Pay the rent (High priority)");
        assertThat(email.subject()).isEqualTo("Rent o'clock");
    }

    @Test
    void markupFromTheAiTheTitleOrTheName_isEscaped_soItStaysText() {
        ReminderEmail email = renderer.render("<b>Evil</b>", "<script>alert(1)</script>", TaskPriority.LOW,
                new ReminderMessage("Hi", "<img src=x onerror=alert(1)> & more"));

        assertThat(email.html()).doesNotContain("<script>", "<img", "<b>Evil")
                .contains("&lt;script&gt;", "&lt;img src=x onerror=alert(1)&gt; &amp; more", "&lt;b&gt;Evil&lt;/b&gt;");
    }
}
