package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.user.UserSummary;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record TaskResponse(
        UUID id,
        String title,
        String description,
        TaskStatus status,
        TaskPriority priority,
        LocalDate dueDate,
        UserSummary owner,
        UserSummary assignee,
        Instant completedAt,
        Instant createdAt,
        Instant updatedAt
) {
}
