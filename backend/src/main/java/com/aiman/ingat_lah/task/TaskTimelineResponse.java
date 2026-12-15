package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** The changes of a team task, oldest first, and the durations of its last completion. */
public record TaskTimelineResponse(
        @Schema(description = "Every change, oldest first. Each item has its own example") List<TimelineEntry> entries,
        @Schema(description = "The measures of the last completion. All empty if the task was never completed") TimelineDurations durations
) {
}
