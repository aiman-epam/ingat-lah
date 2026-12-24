package com.aiman.ingat_lah.task;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A person leaves a team or is removed: their tasks in that team lose the assignee but stay on the board. Writes one
 * {@code ASSIGNED} history row per task, then clears the assignee with one update. Called by the team service inside its
 * transaction, and passes its own time so one leave or removal uses one instant.
 */
@Component
@RequiredArgsConstructor
public class TeamTaskUnassigner {

    private final TaskRepository taskRepository;
    private final TaskHistoryRecorder recorder;

    @Transactional
    public void unassignAll(UUID teamId, UUID formerAssigneeId, UUID changedBy, Instant now) {
        List<UUID> taskIds = taskRepository.findIdsAssignedTo(teamId, formerAssigneeId);
        recorder.unassigned(teamId, taskIds, formerAssigneeId, changedBy, now);
        taskRepository.unassignInTeam(teamId, formerAssigneeId, now);
    }
}
