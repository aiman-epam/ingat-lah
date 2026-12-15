package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.ResponseUtil;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Works out the durations of a team task from its history rows (ADR-0002, ADR-0003). Only the last COMPLETED row is
 * scored, and the measures belong to whoever held the task then. A measure that cannot be worked out is null. "On time"
 * compares the completion date in the zone of the API's response timestamp ({@link ResponseUtil#TIMESTAMP_ZONE}) with the
 * due date, which is a calendar date.
 */
final class TimelineCalculator {

    private TimelineCalculator() {
    }

    /** @param rows the task's rows, oldest first */
    static TimelineDurations calculate(List<TaskHistory> rows, LocalDate dueDate) {
        int completedAt = lastIndexOf(rows, TaskHistoryAction.COMPLETED);
        if (completedAt < 0) {
            return TimelineDurations.NONE;
        }
        TaskHistory completed = rows.get(completedAt);

        // The stretch of the person who held the task: from the latest assignment before the completion, or from creation.
        int startAt = -1;
        UUID holder = null;
        for (int i = completedAt - 1; i >= 0 && startAt < 0; i--) {
            if (rows.get(i).getAction() == TaskHistoryAction.ASSIGNED) {
                startAt = i;
                holder = rows.get(i).getNewValue() == null ? null : UUID.fromString(rows.get(i).getNewValue());
            }
        }
        int createdAt = indexOf(rows, TaskHistoryAction.CREATED, completedAt);
        if (startAt < 0 && createdAt >= 0) {
            startAt = createdAt;
            holder = rows.get(createdAt).getChangedBy().getId();
        }

        int inProgressAt = startAt < 0 ? -1 : firstInProgressAfter(rows, startAt, completedAt);

        return new TimelineDurations(
                startAt < 0 || inProgressAt < 0 ? null : between(rows.get(startAt), rows.get(inProgressAt)),
                inProgressAt < 0 ? null : between(rows.get(inProgressAt), completed),
                createdAt < 0 ? null : between(rows.get(createdAt), completed),
                dueDate == null ? null : !completed.getCreatedAt().atZone(ResponseUtil.TIMESTAMP_ZONE).toLocalDate().isAfter(dueDate),
                holder);
    }

    private static int firstInProgressAfter(List<TaskHistory> rows, int after, int before) {
        for (int i = after + 1; i < before; i++) {
            TaskHistory row = rows.get(i);
            if (row.getAction() == TaskHistoryAction.STATUS_CHANGED && TaskStatus.IN_PROGRESS.name().equals(row.getNewValue())) {
                return i;
            }
        }
        return -1;
    }

    private static int lastIndexOf(List<TaskHistory> rows, TaskHistoryAction action) {
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (rows.get(i).getAction() == action) {
                return i;
            }
        }
        return -1;
    }

    /** The first row with this action before {@code before}. */
    private static int indexOf(List<TaskHistory> rows, TaskHistoryAction action, int before) {
        for (int i = 0; i < before; i++) {
            if (rows.get(i).getAction() == action) {
                return i;
            }
        }
        return -1;
    }

    /** Seconds from one row to the next, or null if the order of the times is wrong. */
    private static Long between(TaskHistory from, TaskHistory to) {
        Instant start = from.getCreatedAt();
        Instant end = to.getCreatedAt();
        long seconds = Duration.between(start, end).getSeconds();
        return seconds < 0 ? null : seconds;
    }
}
