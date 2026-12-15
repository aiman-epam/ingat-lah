package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record UpdateAssigneeRequest(
        @Schema(description = "The task's owner or a current member of its team", example = "0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b") @NotNull UUID assigneeId
) {
}
