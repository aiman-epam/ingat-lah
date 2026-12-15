package com.aiman.ingat_lah.task;

import java.util.List;

/** The changes of a team task, oldest first, and the durations of its last completion. */
public record TaskTimelineResponse(List<TimelineEntry> entries, TimelineDurations durations) {
}
