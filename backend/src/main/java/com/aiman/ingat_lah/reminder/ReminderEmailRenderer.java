package com.aiman.ingat_lah.reminder;

import com.aiman.ingat_lah.task.TaskPriority;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Builds the look of a reminder. Everything that comes from a user or from the AI (name, title, text) is HTML-escaped
 * here, so the AI cannot add markup. The layout is a table with inline styles, because mail clients ignore most CSS.
 * There is no link and no image: nothing is loaded and nothing can be clicked.
 */
@Component
public class ReminderEmailRenderer {

    public ReminderEmail render(String name, String title, TaskPriority priority, ReminderMessage message) {
        String text = "Hi " + name + ",\n\n" + message.body() + "\n\nTask: " + title + " (" + label(priority) + " priority)\n"
                + "Due: today\n\n-- Ingat-lah";
        return new ReminderEmail(message.subject(), text, html(name, title, priority, message));
    }

    private String html(String name, String title, TaskPriority priority, ReminderMessage message) {
        String color = color(priority);
        return """
                <!DOCTYPE html>
                <html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">\
                <title>%1$s</title></head>
                <body style="margin:0;padding:0;background:#f3f0fa;font-family:-apple-system,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#f3f0fa;padding:24px 12px;">
                <tr><td align="center">
                <table role="presentation" width="560" cellpadding="0" cellspacing="0" style="max-width:560px;width:100%%;background:#ffffff;border-radius:16px;overflow:hidden;">
                  <tr><td style="background:#6d28d9;background-image:linear-gradient(135deg,#6d28d9,#ec4899);padding:28px 32px;">
                    <div style="font-size:13px;letter-spacing:2px;text-transform:uppercase;color:#f5d0fe;font-weight:600;">Ingat-lah</div>
                    <div style="font-size:28px;line-height:1.2;color:#ffffff;font-weight:800;margin-top:6px;">Due today</div>
                  </td></tr>
                  <tr><td style="padding:28px 32px 8px 32px;">
                    <div style="font-size:16px;color:#6b7280;margin-bottom:14px;">Hi %2$s,</div>
                    %3$s
                  </td></tr>
                  <tr><td style="padding:8px 32px 28px 32px;">
                    <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#faf8ff;border-left:6px solid %4$s;border-radius:8px;">
                      <tr><td style="padding:16px 18px;">
                        <div style="font-size:12px;letter-spacing:1px;text-transform:uppercase;color:#6b7280;font-weight:700;">Your task</div>
                        <div style="font-size:20px;color:#111827;font-weight:700;margin:6px 0 10px 0;">%5$s</div>
                        <span style="display:inline-block;background:%4$s;color:#ffffff;font-size:12px;font-weight:700;padding:4px 10px;border-radius:999px;">%6$s priority</span>
                        <span style="display:inline-block;background:#ede9fe;color:#5b21b6;font-size:12px;font-weight:700;padding:4px 10px;border-radius:999px;margin-left:6px;">Due today</span>
                      </td></tr>
                    </table>
                  </td></tr>
                  <tr><td style="padding:16px 32px;background:#f9fafb;border-top:1px solid #eee;font-size:12px;color:#9ca3af;text-align:center;">
                    You got this because a task of yours is due today in Ingat-lah.
                  </td></tr>
                </table>
                </td></tr></table>
                </body></html>
                """.formatted(escape(message.subject()), escape(name), paragraphs(message.body()), color, escape(title),
                escape(label(priority)));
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
