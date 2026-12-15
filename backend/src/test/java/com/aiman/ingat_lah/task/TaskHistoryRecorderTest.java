package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class TaskHistoryRecorderTest {

    private static final Instant AT = Instant.parse("2026-12-15T02:00:00Z");

    @Mock
    private TaskHistoryRepository historyRepository;

    @Mock
    private UserRepository userRepository;

    private TaskHistoryRecorder recorder;
    private final User actor = new User();
    private Task teamTask;
    private Task personalTask;

    @BeforeEach
    void setUp() {
        recorder = new TaskHistoryRecorder(historyRepository, userRepository);
        lenient().when(userRepository.getReferenceById(actor.getId())).thenReturn(actor);
        teamTask = task(UUID.randomUUID());
        personalTask = task(null);
    }

    @Test
    void aPersonalTask_writesNothing_forAnyChange() {
        recorder.created(personalTask, actor.getId(), AT);
        recorder.statusChanged(personalTask, TaskStatus.TODO, TaskStatus.DONE, actor.getId(), AT);
        recorder.assigned(personalTask, null, UUID.randomUUID(), actor.getId(), AT);
        recorder.updated(personalTask, new TaskHistoryRecorder.Snapshot("Old", null, TaskPriority.LOW, null), actor.getId(), AT);
        recorder.deleted(personalTask, actor.getId(), AT);

        verifyNoInteractions(historyRepository);
    }

    @Test
    void created_writesOneCreatedRow_naming_whoDidIt() {
        recorder.created(teamTask, actor.getId(), AT);

        TaskHistory row = onlySavedRow();
        assertThat(row.getAction()).isEqualTo(TaskHistoryAction.CREATED);
        assertThat(row.getChangedBy()).isSameAs(actor);
        assertThat(row.getTaskId()).isEqualTo(teamTask.getId());
        assertThat(row.getTeamId()).isEqualTo(teamTask.getTeamId());
        assertThat(row.getCreatedAt()).isEqualTo(AT);
    }

    @Test
    void aMoveToDone_isCompleted_andAnyOtherMove_includingAReopen_isStatusChanged() {
        recorder.statusChanged(teamTask, TaskStatus.IN_PROGRESS, TaskStatus.DONE, actor.getId(), AT);
        assertThat(onlySavedRow().getAction()).isEqualTo(TaskHistoryAction.COMPLETED);

        org.mockito.Mockito.clearInvocations(historyRepository);
        recorder.statusChanged(teamTask, TaskStatus.DONE, TaskStatus.TODO, actor.getId(), AT);
        TaskHistory reopen = onlySavedRow();
        assertThat(reopen.getAction()).isEqualTo(TaskHistoryAction.STATUS_CHANGED);
        assertThat(reopen.getField()).isEqualTo("status");
        assertThat(reopen.getOldValue()).isEqualTo("DONE");
        assertThat(reopen.getNewValue()).isEqualTo("TODO");
    }

    @Test
    void aStatusThatDidNotChange_writesNothing() {
        recorder.statusChanged(teamTask, TaskStatus.DONE, TaskStatus.DONE, actor.getId(), AT);

        verifyNoInteractions(historyRepository);
    }

    @Test
    void assigned_writesTheUserIdsAsText_andNothingForTheSameAssignee() {
        UUID from = UUID.randomUUID();
        UUID to = UUID.randomUUID();

        recorder.assigned(teamTask, from, to, actor.getId(), AT);
        TaskHistory row = onlySavedRow();
        assertThat(row.getAction()).isEqualTo(TaskHistoryAction.ASSIGNED);
        assertThat(row.getField()).isEqualTo("assignee");
        assertThat(row.getOldValue()).isEqualTo(from.toString());
        assertThat(row.getNewValue()).isEqualTo(to.toString());

        org.mockito.Mockito.clearInvocations(historyRepository);
        recorder.assigned(teamTask, to, to, actor.getId(), AT);
        verifyNoInteractions(historyRepository);
    }

    @Test
    void updated_writesOneRowForEachChangedField_andNoneForTheRest() {
        teamTask.setTitle("New title");
        teamTask.setPriority(TaskPriority.HIGH);
        teamTask.setDueDate(LocalDate.of(2026, 12, 31));
        TaskHistoryRecorder.Snapshot before = new TaskHistoryRecorder.Snapshot("Old title", "same", TaskPriority.LOW, null);
        teamTask.setDescription("same");

        recorder.updated(teamTask, before, actor.getId(), AT);

        List<TaskHistory> rows = savedRows();
        assertThat(rows).extracting(TaskHistory::getField).containsExactlyInAnyOrder("title", "priority", "dueDate");
        assertThat(rows).allMatch(row -> row.getAction() == TaskHistoryAction.UPDATED);
        TaskHistory dueDate = rows.stream().filter(row -> row.getField().equals("dueDate")).findFirst().orElseThrow();
        assertThat(dueDate.getOldValue()).isNull();
        assertThat(dueDate.getNewValue()).isEqualTo("2026-12-31");
    }

    @Test
    void updated_withNothingChanged_writesNothing() {
        teamTask.setTitle("Same");
        TaskHistoryRecorder.Snapshot before = recorder.snapshot(teamTask);

        recorder.updated(teamTask, before, actor.getId(), AT);

        assertThat(savedRows()).isEmpty();
    }

    @Test
    void deleted_writesOneDeletedRow() {
        recorder.deleted(teamTask, actor.getId(), AT);

        assertThat(onlySavedRow().getAction()).isEqualTo(TaskHistoryAction.DELETED);
    }

    @Test
    void unassigned_writesOneAssignedRowPerTask_withNoNewValue() {
        UUID leaver = UUID.randomUUID();
        UUID team = UUID.randomUUID();
        List<UUID> taskIds = List.of(UUID.randomUUID(), UUID.randomUUID());

        recorder.unassigned(team, taskIds, leaver, actor.getId(), AT);

        List<TaskHistory> rows = savedRows();
        assertThat(rows).extracting(TaskHistory::getTaskId).containsExactlyElementsOf(taskIds);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getAction()).isEqualTo(TaskHistoryAction.ASSIGNED);
            assertThat(row.getOldValue()).isEqualTo(leaver.toString());
            assertThat(row.getNewValue()).isNull();
            assertThat(row.getChangedBy()).isSameAs(actor);
            assertThat(row.getTeamId()).isEqualTo(team);
        });
        verify(historyRepository, never()).save(any());
    }

    @Test
    void theHistoryRepository_cannotUpdateOrDeleteARow() {
        assertThat(Arrays.stream(TaskHistoryRepository.class.getMethods()).map(Method::getName))
                .noneMatch(name -> name.startsWith("delete") || name.startsWith("remove") || name.startsWith("update") || name.contains("flush"));
    }

    private TaskHistory onlySavedRow() {
        ArgumentCaptor<TaskHistory> row = ArgumentCaptor.forClass(TaskHistory.class);
        verify(historyRepository).save(row.capture());
        return row.getValue();
    }

    @SuppressWarnings("unchecked")
    private List<TaskHistory> savedRows() {
        ArgumentCaptor<Iterable<TaskHistory>> rows = ArgumentCaptor.forClass(Iterable.class);
        verify(historyRepository).saveAll(rows.capture());
        List<TaskHistory> list = new java.util.ArrayList<>();
        rows.getValue().forEach(list::add);
        return list;
    }

    private Task task(UUID teamId) {
        Task task = new Task();
        task.setTitle("Task");
        task.setTeamId(teamId);
        return task;
    }
}
