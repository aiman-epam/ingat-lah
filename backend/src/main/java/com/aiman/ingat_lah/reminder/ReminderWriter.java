package com.aiman.ingat_lah.reminder;

/** Writes the text of a reminder. An implementation that cannot do it throws, and the caller uses the template. */
public interface ReminderWriter {

    ReminderMessage write(ReminderContext context);
}
