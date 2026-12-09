package com.aiman.ingat_lah.task;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * No status (new tasks start as TODO), no owner (taken from the JWT) and no assignee (set to the owner).
 *
 * @param priority optional, defaults to MEDIUM
 */
public record CreateTaskRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 2000) String description,
        TaskPriority priority,
        LocalDate dueDate
) {
}
