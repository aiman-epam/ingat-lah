package com.aiman.ingat_lah.reminder;

/** The subject and the plain text body of a reminder, without the greeting. */
public record ReminderMessage(String subject, String body) {
}
