package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The one place that writes {@code task_history}. {@code TaskServiceImpl} calls it in the same transaction as the change, so
 * a change that rolls back leaves no row. It writes nothing for a personal task (no team) and nothing when a value did not
 * change. A {@code @Component}, not a {@code @Service}, so the logging aspect does not wrap it.
 */
@Component
@RequiredArgsConstructor
public class TaskHistoryRecorder {

    private final TaskHistoryRepository historyRepository;
    private final UserRepository userRepository;

    /** The editable fields of a task, taken before an update, so the update can write one row per changed field. */
    record Snapshot(String title, String description, TaskPriority priority, java.time.LocalDate dueDate) {
    }

    Snapshot snapshot(Task task) {
        return new Snapshot(task.getTitle(), task.getDescription(), task.getPriority(), task.getDueDate());
    }

    void created(Task task, UUID changedBy, Instant at) {
        if (isTeamTask(task)) {
            historyRepository.save(row(task, changedBy, TaskHistoryAction.CREATED, null, null, null, at));
        }
    }

    /** A move to DONE is COMPLETED, and every other move, including a reopen, is STATUS_CHANGED. */
    void statusChanged(Task task, TaskStatus from, TaskStatus to, UUID changedBy, Instant at) {
        if (isTeamTask(task) && from != to) {
            TaskHistoryAction action = to == TaskStatus.DONE ? TaskHistoryAction.COMPLETED : TaskHistoryAction.STATUS_CHANGED;
            historyRepository.save(row(task, changedBy, action, "status", from.name(), to.name(), at));
        }
    }

    void assigned(Task task, UUID from, UUID to, UUID changedBy, Instant at) {
        if (isTeamTask(task) && !Objects.equals(from, to)) {
            historyRepository.save(row(task, changedBy, TaskHistoryAction.ASSIGNED, "assignee", text(from), text(to), at));
        }
    }

    /** One row for every field that is different from the snapshot. */
    void updated(Task task, Snapshot before, UUID changedBy, Instant at) {
        if (!isTeamTask(task)) {
            return;
        }
        List<TaskHistory> rows = new ArrayList<>();
        addIfChanged(rows, task, changedBy, "title", before.title(), task.getTitle(), at);
        addIfChanged(rows, task, changedBy, "description", before.description(), task.getDescription(), at);
        addIfChanged(rows, task, changedBy, "priority", before.priority(), task.getPriority(), at);
        addIfChanged(rows, task, changedBy, "dueDate", before.dueDate(), task.getDueDate(), at);
        historyRepository.saveAll(rows);
    }

    void deleted(Task task, UUID changedBy, Instant at) {
        if (isTeamTask(task)) {
            historyRepository.save(row(task, changedBy, TaskHistoryAction.DELETED, null, null, null, at));
        }
    }

    /** A person left or was removed: each of their tasks in the team loses its assignee. */
    void unassigned(UUID teamId, List<UUID> taskIds, UUID formerAssignee, UUID changedBy, Instant at) {
        User actor = userRepository.getReferenceById(changedBy);
        historyRepository.saveAll(taskIds.stream()
                .map(taskId -> TaskHistory.of(taskId, teamId, actor, TaskHistoryAction.ASSIGNED, "assignee", text(formerAssignee), null, at))
                .toList());
    }

    private void addIfChanged(List<TaskHistory> rows, Task task, UUID changedBy, String field, Object from, Object to, Instant at) {
        if (!Objects.equals(from, to)) {
            rows.add(row(task, changedBy, TaskHistoryAction.UPDATED, field, text(from), text(to), at));
        }
    }

    private TaskHistory row(Task task, UUID changedBy, TaskHistoryAction action, String field, String oldValue, String newValue, Instant at) {
        return TaskHistory.of(task.getId(), task.getTeamId(), userRepository.getReferenceById(changedBy), action, field, oldValue, newValue, at);
    }

    private static boolean isTeamTask(Task task) {
        return task.getTeamId() != null;
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }
}
