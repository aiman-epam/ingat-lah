package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Full replacement of the editable fields (PUT): a missing {@code description} or {@code dueDate} clears it.
 * {@code version} must be the one the client last saw, or the update is rejected with 409.
 */
public record UpdateTaskRequest(
        @Schema(description = "The version from the last response. A different one means the task changed since (409)", example = "3") @NotNull Long version,
        @Schema(example = "Write the final project report") @NotBlank @Size(max = 200) String title,
        @Schema(description = "Leave it out to clear it", example = "Cover slices 1 to 6 and the CI setup") @Size(max = 2000) String description,
        @Schema(example = "IN_PROGRESS") @NotNull TaskStatus status,
        @Schema(example = "HIGH") @NotNull TaskPriority priority,
        @Schema(description = "A date, no time. Leave it out to clear it", example = "2026-12-31") LocalDate dueDate
) {
}
