package com.aiman.ingat_lah.reminder;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.LocalTime;

/**
 * Settings of the due date reminder (see {@code app.reminder} in application.yaml). The mail and AI secrets are not
 * here: they are {@code spring.mail.*} and {@code app.ai.api-key}.
 *
 * @param enabled   the scheduler runs only when true. Tests turn it off.
 * @param sendFrom  a task due today is reminded from this time on, Malaysia time
 * @param batchSize the most reminders sent in one run, so a first run after a long stop cannot flood the mail account
 *                  or the AI
 */
@ConfigurationProperties("app.reminder")
public record ReminderProperties(boolean enabled, LocalTime sendFrom, int batchSize, Duration aiTimeout, String aiModel,
                                 String aiApiKey) {

    /** The key is a secret: it must not show up in a log or an error that prints this record. */
    @Override
    public String toString() {
        return "ReminderProperties[enabled=" + enabled + ", sendFrom=" + sendFrom + ", batchSize=" + batchSize
                + ", aiModel=" + aiModel + "]";
    }
}
