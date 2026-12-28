package com.aiman.ingat_lah.reminder;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the reminder job every few minutes, not once at 10:00, so a restart or a crash around 10:00 loses nothing: the
 * next run after 10:00 sends what is left. The time check is in {@link ReminderService}.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.reminder.enabled", havingValue = "true")
public class ReminderScheduler {

    private final ReminderService reminderService;

    @Scheduled(cron = "${app.reminder.cron}", zone = "Asia/Kuala_Lumpur")
    public void run() {
        reminderService.sendDueReminders();
    }
}
