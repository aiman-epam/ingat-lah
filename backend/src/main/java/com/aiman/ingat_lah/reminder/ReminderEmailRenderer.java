package com.aiman.ingat_lah.reminder;

import com.aiman.ingat_lah.task.TaskPriority;
import com.aiman.ingat_lah.mail.MailTemplates;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Builds the look of a reminder. Everything that comes from a user or from the AI (name, title, text) is HTML-escaped
 * here, so the AI cannot add markup. The layout is in {@code resources/mail/} (see {@link MailTemplates}).
 * There is no link and no image: nothing is loaded and nothing can be clicked.
 */
@Component
@RequiredArgsConstructor
public class ReminderEmailRenderer {

    private final MailTemplates templates;

    public ReminderEmail render(String name, String title, TaskPriority priority, ReminderMessage message) {
        String text = "Hi " + name + ",\n\n" + message.body() + "\n\nTask: " + title + " (" + label(priority) + " priority)\n"
                + "Due: today\n\n-- Ingat-lah";
        return new ReminderEmail(message.subject(), text, html(name, title, priority, message));
    }

    private String html(String name, String title, TaskPriority priority, ReminderMessage message) {
        return templates.render("reminder", Map.of(
                "pageTitle", message.subject(),
                "heading", "Due today",
                "footer", "You got this because a task of yours is due today in Ingat-lah.",
                "name", name,
                "title", title,
                "priority", label(priority),
                "priorityColor", color(priority),
                // Built and escaped here, so it goes in as it is.
                "message", paragraphs(message.body())));
    }

    /** Blank lines split paragraphs, a single line break stays a line break. Escaped first, so the text stays text. */
    private static String paragraphs(String body) {
        return Arrays.stream(body.split("\\n\\s*\\n"))
                .map(String::strip)
                .filter(p -> !p.isEmpty())
                .map(p -> "<p style=\"font-size:17px;line-height:1.6;color:#1f2937;margin:0 0 14px 0;\">"
                        + escape(p).replace("\n", "<br>") + "</p>")
                .collect(Collectors.joining("\n"));
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value);
    }

    private static String label(TaskPriority priority) {
        String name = priority.name().toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String color(TaskPriority priority) {
        return switch (priority) {
            case HIGH -> "#dc2626";
            case MEDIUM -> "#d97706";
            case LOW -> "#16a34a";
        };
    }
}
