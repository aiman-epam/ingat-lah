package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * The one way to reach a team: you are a member of it and it is not deleted. Anyone else gets the same 404.
 * A {@code @Component}, not a {@code @Service}, so the logging aspect does not wrap it.
 */
@Component
@RequiredArgsConstructor
class TeamAccess {

    private static final String TEAM_NOT_FOUND_MSG = "Team not found";
    private static final String LEADER_ONLY_MSG = "Only the team leader can do this";

    private final TeamRepository teamRepository;
    private final TeamMemberRepository memberRepository;

    TeamMember member(UUID teamId, UUID userId) {
        return memberRepository.findMembership(teamId, userId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_NOT_FOUND_MSG));
    }

    /**
     * For every change to a team's members or invite: the team row is locked first, then the membership is read. A request
     * that waits for the lock reads the role after the other one has committed, so a leader who just handed over cannot
     * still act as the leader. Reads the role after the lock, never before.
     */
    TeamMember memberForUpdate(UUID teamId, UUID userId) {
        teamRepository.findByIdForUpdate(teamId).orElseThrow(() -> new ResourceNotFoundException(TEAM_NOT_FOUND_MSG));
        return member(teamId, userId);
    }

    /** A member gets 403, because they already know the team exists. A non-member still gets 404. */
    TeamMember leaderForUpdate(UUID teamId, UUID userId) {
        TeamMember membership = memberForUpdate(teamId, userId);
        if (!membership.isLeader()) {
            throw new ForbiddenException(LEADER_ONLY_MSG);
        }
        return membership;
    }
}
