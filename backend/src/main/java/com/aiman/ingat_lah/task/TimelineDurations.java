package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * How fast the last completion was. Every measure is empty when it cannot be worked out, never zero or negative, and all
 * are empty for a task that has not been completed.
 */
public record TimelineDurations(
        @Schema(description = "From the assignment (or creation) to the first move to IN_PROGRESS, in seconds", example = "5400") Long timeToStartSeconds,
        @Schema(description = "From that move to the completion, in seconds", example = "104400") Long timeToFinishSeconds,
        @Schema(description = "From creation to the completion, in seconds", example = "109800") Long leadTimeSeconds,
        @Schema(description = "The completion date in Malaysia time is on or before the due date. Empty without a due date", example = "true") Boolean finishedOnTime,
        @Schema(description = "Who held the task when it was completed. Empty if it had no assignee", example = "0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b") UUID heldByUserId
) {

    static final TimelineDurations NONE = new TimelineDurations(null, null, null, null, null);
}
