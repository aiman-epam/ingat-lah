package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * Only the new status. This is why the endpoint exists: a Start or Done button must not have to send the whole task,
 * because a stale copy of the other fields would overwrite what the user changed somewhere else.
 */
public record UpdateTaskStatusRequest(
        @Schema(description = "The new status", example = "IN_PROGRESS") @NotNull TaskStatus status
) {
}
