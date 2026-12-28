package com.aiman.ingat_lah.reminder;

/** One email in two forms: the HTML for most clients and the plain text for the rest. */
public record ReminderEmail(String subject, String text, String html) {
}
