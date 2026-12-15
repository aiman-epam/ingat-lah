package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record UpdateAssigneeRequest(
        @Schema(description = "A current member of the task's team. For a personal task: its owner", example = "0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b") @NotNull UUID assigneeId
) {
}
