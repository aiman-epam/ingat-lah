package com.aiman.ingat_lah.reminder;

import com.aiman.ingat_lah.task.TaskPriority;

/** What the writer may know about a task. Only the title and the priority: no description, name or email. */
public record ReminderContext(String title, TaskPriority priority) {
}
