package com.aiman.ingat_lah.reminder;

import com.aiman.ingat_lah.task.Task;
import com.aiman.ingat_lah.task.TaskRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * Sends the reminder of every task that is due today. A {@code @Component}, not a {@code @Service}, so the service log
 * aspect does not write a line for each run (one every few minutes).
 * <p>
 * Each task is claimed first, by one UPDATE that checks the task again ({@link TaskRepository#claimReminder}). Only the
 * instance that wins the claim sends, so two instances never send twice. If the mail fails, the claim is given back and
 * the next run tries again, on the same day only.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReminderService {

    static final ZoneId MALAYSIA = ZoneId.of("Asia/Kuala_Lumpur");

    private final TaskRepository taskRepository;
    private final EmailSender emailSender;
    private final AnthropicReminderWriter aiWriter;
    private final TemplateReminderWriter templateWriter;
    private final ReminderEmailRenderer renderer;
    private final ReminderProperties properties;
    private final Clock clock;

    /** @return how many reminders were sent in this run */
    public int sendDueReminders() {
        ZonedDateTime now = clock.instant().atZone(MALAYSIA);
        if (now.toLocalTime().isBefore(properties.sendFrom())) {
            return 0;
        }
        LocalDate today = now.toLocalDate();
        List<Task> due = taskRepository.findDueForReminder(today, PageRequest.of(0, properties.batchSize()));
        int sent = 0;
        for (Task task : due) {
            if (remind(task, today)) {
                sent++;
            }
        }
        if (!due.isEmpty()) {
            log.info("Due date reminders: {} due, {} sent", due.size(), sent);
        }
        return sent;
    }

    private boolean remind(Task task, LocalDate today) {
        Instant claimedAt = clock.instant();
        if (taskRepository.claimReminder(task.getId(), task.getAssignee().getId(), today, claimedAt) == 0) {
            return false;
        }
        try {
            ReminderContext context = new ReminderContext(task.getTitle(), task.getPriority());
            ReminderMessage message = write(context);
            ReminderEmail email = renderer.render(task.getAssignee().getFullName(), task.getTitle(), task.getPriority(), message);
            emailSender.send(task.getAssignee().getEmail(), email.subject(), email.text(), email.html());
            return true;
        } catch (RuntimeException e) {
            // Not the exception message: a mail error can hold the address.
            log.warn("Reminder for task {} was not sent: {}", task.getId(), e.getClass().getSimpleName());
            release(task, claimedAt);
            return false;
        }
    }

    /** A release that fails (the database is down) must not stop the rest of the run. */
    private void release(Task task, Instant claimedAt) {
        try {
            taskRepository.releaseReminder(task.getId(), claimedAt);
        } catch (RuntimeException e) {
            log.error("Reminder claim of task {} was not released: {}", task.getId(), e.getClass().getSimpleName());
        }
    }

    private ReminderMessage write(ReminderContext context) {
        try {
            return aiWriter.write(context);
        } catch (RuntimeException e) {
            log.debug("The AI reminder failed, using the template: {}", e.getClass().getSimpleName());
            return templateWriter.write(context);
        }
    }
}
