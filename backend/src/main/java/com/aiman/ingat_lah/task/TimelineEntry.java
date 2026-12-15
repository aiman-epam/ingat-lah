package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.user.UserSummary;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/** One change to a team task. For an assignment, the old and new values are user ids. */
public record TimelineEntry(
        @Schema(example = "STATUS_CHANGED") TaskHistoryAction action,
        @Schema(description = "What changed. Empty for CREATED and DELETED", example = "status") String field,
        @Schema(example = "TODO") String oldValue,
        @Schema(example = "IN_PROGRESS") String newValue,
        @Schema(description = "Who made the change") UserSummary changedBy,
        @Schema(example = "2026-12-15T02:30:00Z") Instant createdAt
) {
}
