package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

/**
 * No status (new tasks start as TODO), no owner (taken from the JWT) and no assignee (set to the owner). The team
 * is optional and checked against the caller's memberships.
 *
 * @param priority optional, defaults to MEDIUM
 */
public record CreateTaskRequest(
        @Schema(description = "What to do", example = "Write the project report") @NotBlank @Size(max = 200) String title,
        @Schema(example = "Cover slices 1 to 6 and the CI setup") @Size(max = 2000) String description,
        @Schema(description = "Defaults to MEDIUM", example = "HIGH") TaskPriority priority,
        @Schema(description = "A date, no time", example = "2026-12-31") LocalDate dueDate,
        @Schema(description = "Put the task on a team board. You must be a member. Leave it out for a personal task", example = "0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b") UUID teamId
) {
}
