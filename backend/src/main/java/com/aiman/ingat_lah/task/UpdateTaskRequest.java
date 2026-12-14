package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Full replacement of the editable fields (PUT): a missing {@code description} or {@code dueDate} clears it.
 */
public record UpdateTaskRequest(
        @Schema(example = "Write the final project report") @NotBlank @Size(max = 200) String title,
        @Schema(description = "Leave it out to clear it", example = "Cover slices 1 to 6 and the CI setup") @Size(max = 2000) String description,
        @Schema(example = "IN_PROGRESS") @NotNull TaskStatus status,
        @Schema(example = "HIGH") @NotNull TaskPriority priority,
        @Schema(description = "A date, no time. Leave it out to clear it", example = "2026-12-31") LocalDate dueDate
) {
}
