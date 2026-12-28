package com.aiman.ingat_lah.reminder;

import org.springframework.stereotype.Component;

/** The fixed text. Used whenever the AI writer fails, so a reminder is never lost because of it. */
@Component
public class TemplateReminderWriter implements ReminderWriter {

    @Override
    public ReminderMessage write(ReminderContext context) {
        return new ReminderMessage(
                "Reminder: \"" + context.title() + "\" is due today",
                "Your task \"" + context.title() + "\" (" + context.priority().name().toLowerCase() + " priority) is due today.\n"
                        + "Open Ingat-lah to finish it or to move the date.");
    }
}
