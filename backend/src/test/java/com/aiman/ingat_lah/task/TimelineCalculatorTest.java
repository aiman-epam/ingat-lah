package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.user.User;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TimelineCalculatorTest {

    private static final Instant MON_09 = Instant.parse("2026-12-14T01:00:00Z");
    private final User leader = user();
    private final User bob = user();
    private final User carl = user();
    private final UUID taskId = UUID.randomUUID();
    private final UUID teamId = UUID.randomUUID();
    private final List<TaskHistory> rows = new ArrayList<>();

    @Test
    void aNormalTask_hasAllFourMeasures_andBelongsToTheAssignee() {
        created(MON_09);
        assigned(MON_09, null, bob);
        status(MON_09.plus(Duration.ofMinutes(90)), "TODO", "IN_PROGRESS");
        completed(MON_09.plus(Duration.ofHours(30)).plus(Duration.ofMinutes(30)));

        TimelineDurations durations = TimelineCalculator.calculate(rows, LocalDate.of(2026, 12, 16));

        assertThat(durations.timeToStartSeconds()).isEqualTo(Duration.ofMinutes(90).getSeconds());
        assertThat(durations.timeToFinishSeconds()).isEqualTo(Duration.ofHours(29).getSeconds());
        assertThat(durations.leadTimeSeconds()).isEqualTo(Duration.ofHours(30).plusMinutes(30).getSeconds());
        assertThat(durations.finishedOnTime()).isTrue();
        assertThat(durations.heldByUserId()).isEqualTo(bob.getId());
    }

    @Test
    void aTaskThatWasNeverCompleted_hasNoMeasures() {
        created(MON_09);
        status(MON_09.plusSeconds(60), "TODO", "IN_PROGRESS");

        assertThat(TimelineCalculator.calculate(rows, LocalDate.of(2026, 12, 16))).isEqualTo(TimelineDurations.NONE);
    }

    @Test
    void aReassignedTask_isMeasuredFromTheLatestAssignmentBeforeTheCompletion() {
        created(MON_09);
        assigned(MON_09, null, bob);
        status(MON_09.plus(Duration.ofHours(1)), "TODO", "IN_PROGRESS");
        assigned(MON_09.plus(Duration.ofHours(10)), bob, carl);
        completed(MON_09.plus(Duration.ofHours(20)));

        TimelineDurations durations = TimelineCalculator.calculate(rows, null);

        assertThat(durations.heldByUserId()).isEqualTo(carl.getId());
        assertThat(durations.timeToStartSeconds()).as("Carl never moved it to IN_PROGRESS himself").isNull();
        assertThat(durations.timeToFinishSeconds()).isNull();
        assertThat(durations.leadTimeSeconds()).as("the whole task").isEqualTo(Duration.ofHours(20).getSeconds());
    }

    @Test
    void aReassignedTask_whereTheNewHolderStartsIt_countsFromTheHandOver() {
        created(MON_09);
        assigned(MON_09, null, bob);
        assigned(MON_09.plus(Duration.ofHours(10)), bob, carl);
        status(MON_09.plus(Duration.ofHours(11)), "TODO", "IN_PROGRESS");
        completed(MON_09.plus(Duration.ofHours(15)));

        TimelineDurations durations = TimelineCalculator.calculate(rows, null);

        assertThat(durations.timeToStartSeconds()).isEqualTo(Duration.ofHours(1).getSeconds());
        assertThat(durations.timeToFinishSeconds()).isEqualTo(Duration.ofHours(4).getSeconds());
        assertThat(durations.heldByUserId()).isEqualTo(carl.getId());
    }

    @Test
    void aReopenedTask_isScoredOnItsLastCompletionOnly() {
        created(MON_09);
        assigned(MON_09, null, bob);
        status(MON_09.plus(Duration.ofHours(1)), "TODO", "IN_PROGRESS");
        completed(MON_09.plus(Duration.ofHours(5)));
        status(MON_09.plus(Duration.ofHours(6)), "DONE", "IN_PROGRESS");
        completed(MON_09.plus(Duration.ofHours(9)));

        TimelineDurations durations = TimelineCalculator.calculate(rows, null);

        assertThat(durations.leadTimeSeconds()).isEqualTo(Duration.ofHours(9).getSeconds());
        assertThat(durations.timeToFinishSeconds()).as("last COMPLETED minus the first move to IN_PROGRESS").isEqualTo(Duration.ofHours(8).getSeconds());
    }

    @Test
    void aTaskMovedStraightFromTodoToDone_hasNoStartOrFinish_butHasALeadTimeAndOnTime() {
        created(MON_09);
        assigned(MON_09, null, bob);
        completed(MON_09.plus(Duration.ofHours(3)));

        TimelineDurations durations = TimelineCalculator.calculate(rows, LocalDate.of(2026, 12, 14));

        assertThat(durations.timeToStartSeconds()).isNull();
        assertThat(durations.timeToFinishSeconds()).isNull();
        assertThat(durations.leadTimeSeconds()).isEqualTo(Duration.ofHours(3).getSeconds());
        assertThat(durations.finishedOnTime()).isTrue();
    }

    @Test
    void withoutAssignments_thePersonWhoCreatedItIsTheHolder_andTheTimeToStartCountsFromCreation() {
        created(MON_09);
        status(MON_09.plus(Duration.ofMinutes(10)), "TODO", "IN_PROGRESS");
        completed(MON_09.plus(Duration.ofHours(1)));

        TimelineDurations durations = TimelineCalculator.calculate(rows, null);

        assertThat(durations.heldByUserId()).isEqualTo(leader.getId());
        assertThat(durations.timeToStartSeconds()).isEqualTo(Duration.ofMinutes(10).getSeconds());
    }

    @Test
    void aTaskUnassignedWhenItWasCompleted_hasNoHolder() {
        created(MON_09);
        assigned(MON_09, null, bob);
        assigned(MON_09.plus(Duration.ofHours(1)), bob, null);
        completed(MON_09.plus(Duration.ofHours(2)));

        assertThat(TimelineCalculator.calculate(rows, null).heldByUserId()).isNull();
    }

    @Test
    void onTime_comparesTheCompletionDateInMalaysiaTime_withTheDueDate() {
        created(MON_09);
        // 2026-12-31 16:30 UTC is 2027-01-01 00:30 in Malaysia.
        completed(Instant.parse("2026-12-31T16:30:00Z"));

        assertThat(TimelineCalculator.calculate(rows, LocalDate.of(2026, 12, 31)).finishedOnTime()).as("a day late in Malaysia").isFalse();
        assertThat(TimelineCalculator.calculate(rows, LocalDate.of(2027, 1, 1)).finishedOnTime()).isTrue();
        assertThat(TimelineCalculator.calculate(rows, null).finishedOnTime()).as("no due date").isNull();
    }

    @Test
    void aMeasureWhoseTimesAreOutOfOrder_isNullNotNegative() {
        created(MON_09.plus(Duration.ofHours(5)));
        completed(MON_09);

        assertThat(TimelineCalculator.calculate(rows, null).leadTimeSeconds()).isNull();
    }

    @Test
    void aTaskWithoutACreatedRow_hasNoLeadTime() {
        assigned(MON_09, null, bob);
        status(MON_09.plusSeconds(60), "TODO", "IN_PROGRESS");
        completed(MON_09.plusSeconds(120));

        TimelineDurations durations = TimelineCalculator.calculate(rows, null);

        assertThat(durations.leadTimeSeconds()).isNull();
        assertThat(durations.timeToStartSeconds()).isEqualTo(60);
        assertThat(durations.timeToFinishSeconds()).isEqualTo(60);
    }

    private void created(Instant at) {
        rows.add(TaskHistory.of(taskId, teamId, leader, TaskHistoryAction.CREATED, null, null, null, at));
    }

    private void assigned(Instant at, User from, User to) {
        rows.add(TaskHistory.of(taskId, teamId, leader, TaskHistoryAction.ASSIGNED, "assignee",
                from == null ? null : from.getId().toString(), to == null ? null : to.getId().toString(), at));
    }

    private void status(Instant at, String from, String to) {
        rows.add(TaskHistory.of(taskId, teamId, bob, TaskHistoryAction.STATUS_CHANGED, "status", from, to, at));
    }

    private void completed(Instant at) {
        rows.add(TaskHistory.of(taskId, teamId, bob, TaskHistoryAction.COMPLETED, "status", "IN_PROGRESS", "DONE", at));
    }

    private static User user() {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName("Test");
        return user;
    }
}
