package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.annotations.media.Schema;
import com.aiman.ingat_lah.user.UserSummary;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record TaskResponse(
        @Schema(example = "0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b") UUID id,
        @Schema(description = "Changes by 1 on every edit. Send it back on PUT", example = "3") long version,
        @Schema(example = "Write the project report") String title,
        @Schema(example = "Cover slices 1 to 6 and the CI setup") String description,
        @Schema(example = "TODO") TaskStatus status,
        @Schema(example = "HIGH") TaskPriority priority,
        @Schema(description = "A date, no time", example = "2026-12-31") LocalDate dueDate,
        @Schema(description = "The team that shares this task. Empty for a personal task", example = "0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b") UUID teamId,
        UserSummary owner,
        @Schema(description = "The owner for a personal task. In a team task: a member, or empty after the assignee left the team") UserSummary assignee,
        @Schema(description = "Set when the status becomes DONE, empty otherwise", example = "2026-12-14T08:30:00Z") Instant completedAt,
        @Schema(example = "2026-12-10T02:15:00Z") Instant createdAt,
        @Schema(example = "2026-12-14T08:30:00Z") Instant updatedAt
) {
}
