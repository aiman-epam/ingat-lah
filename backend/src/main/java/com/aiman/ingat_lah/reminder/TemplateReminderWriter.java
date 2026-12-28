package com.aiman.ingat_lah.reminder;

import org.springframework.stereotype.Component;

import java.util.Locale;

/** The fixed text. Used whenever the AI writer fails, so a reminder is never lost because of it. */
@Component
public class TemplateReminderWriter implements ReminderWriter {

    @Override
    public ReminderMessage write(ReminderContext context) {
        // A title is one line in the app, but nothing in the API stops a line break: a subject must never hold one.
        String title = context.title().replaceAll("[\\r\\n]+", " ");
        return new ReminderMessage(
                "Reminder: \"" + title + "\" is due today",
                "Your task \"" + title + "\" (" + context.priority().name().toLowerCase(Locale.ROOT) + " priority) is due today.\n"
                        + "Open Ingat-lah to finish it or to move the date.");
    }
}
