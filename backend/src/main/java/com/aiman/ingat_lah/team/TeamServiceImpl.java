package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.PageResponse;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.task.TeamTaskUnassigner;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TeamServiceImpl implements TeamService {

    private final TeamRepository teamRepository;
    private final TeamMemberRepository memberRepository;
    private final UserRepository userRepository;
    private final TeamTaskUnassigner taskUnassigner;
    private final TeamAccess access;
    private final TeamMapper teamMapper;
    private final Clock clock;

    @Override
    @Transactional
    public TeamResponse create(CreateTeamRequest request, UUID userId) {
        User creator = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("User no longer exists"));

        Team team = new Team();
        team.setName(request.name().trim());
        team.setDescription(cleaned(request.description()));
        teamRepository.save(team);
        TeamMember leader = memberRepository.saveAndFlush(TeamMember.of(team, creator, TeamRole.LEADER));

        log.info("User {} created team {}", userId, team.getId());
        return teamMapper.toResponse(leader);
    }

    @Override
    @Transactional
    public TeamResponse updateDescription(UUID teamId, UpdateTeamRequest request, UUID userId) {
        TeamMember leader = access.leaderForUpdate(teamId, userId);
        leader.getTeam().setDescription(cleaned(request.description()));

        log.info("User {} changed the description of team {}", userId, teamId);
        return teamMapper.toResponse(leader);
    }

    /** Blank is the same as none, so the column holds NULL or text with something in it. */
    private static String cleaned(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        return description.trim();
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TeamResponse> listMine(Pageable pageable, UUID userId) {
        Pageable sorted = fixedOrder(pageable, Sort.by("team.name", "id"));
        return PageResponse.of(memberRepository.findMine(userId, sorted).map(teamMapper::toResponse));
    }

    @Override
    @Transactional(readOnly = true)
    public TeamResponse get(UUID teamId, UUID userId) {
        return teamMapper.toResponse(access.member(teamId, userId));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TeamMemberResponse> listMembers(UUID teamId, Pageable pageable, UUID userId) {
        access.member(teamId, userId);
        Pageable sorted = fixedOrder(pageable, Sort.by("createdAt", "id"));
        return PageResponse.of(memberRepository.findByTeamId(teamId, sorted).map(teamMapper::toMemberResponse));
    }

    @Override
    @Transactional
    public void leave(UUID teamId, UUID userId) {
        TeamMember membership = access.memberForUpdate(teamId, userId);
        if (membership.isLeader()) {
            throw new ConflictException("The leader cannot leave. Hand over the leadership or delete the team");
        }
        memberRepository.delete(membership);
        unassignTasksOf(teamId, userId, userId, Instant.now(clock));
        log.info("User {} left team {}", userId, teamId);
    }

    @Override
    @Transactional
    public void removeMember(UUID teamId, UUID memberUserId, UUID userId) {
        access.leaderForUpdate(teamId, userId);
        if (memberUserId.equals(userId)) {
            throw new BadRequestException("The leader cannot remove themselves. Hand over the leadership or delete the team");
        }
        TeamMember target = memberRepository.findMembership(teamId, memberUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found"));
        memberRepository.delete(target);
        unassignTasksOf(teamId, memberUserId, userId, Instant.now(clock));
        log.info("User {} removed user {} from team {}", userId, memberUserId, teamId);
    }

    @Override
    @Transactional
    public void handOverLeadership(UUID teamId, UUID newLeaderId, UUID userId) {
        TeamMember current = access.leaderForUpdate(teamId, userId);
        if (newLeaderId.equals(userId)) {
            throw new BadRequestException("You are already the leader");
        }
        TeamMember next = memberRepository.findMembership(teamId, newLeaderId)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found"));

        // The old leader is demoted and flushed first, so the one-leader index never sees two leaders.
        current.setRole(TeamRole.MEMBER);
        memberRepository.saveAndFlush(current);
        next.setRole(TeamRole.LEADER);
        memberRepository.saveAndFlush(next);
        log.info("User {} handed team {} to user {}", userId, teamId, newLeaderId);
    }

    @Override
    @Transactional
    public void delete(UUID teamId, UUID userId) {
        TeamMember membership = access.leaderForUpdate(teamId, userId);
        membership.getTeam().markDeleted(Instant.now(clock));
        teamRepository.save(membership.getTeam());
        log.info("User {} deleted team {}", userId, teamId);
    }

    /** A task of the team that was assigned to the person who is gone stays on the board, without an assignee. */
    private void unassignTasksOf(UUID teamId, UUID formerAssigneeId, UUID changedBy, Instant now) {
        memberRepository.flush();
        taskUnassigner.unassignAll(teamId, formerAssigneeId, changedBy, now);
    }

    /** Lists have one fixed order, so a {@code sort} parameter is a 400. The id last keeps pages stable. */
    private static Pageable fixedOrder(Pageable pageable, Sort sort) {
        if (pageable.getSort().isSorted()) {
            throw new BadRequestException("These lists have a fixed order. Remove the sort parameter");
        }
        if ((long) pageable.getPageNumber() * pageable.getPageSize() > Integer.MAX_VALUE) {
            throw new BadRequestException("Page number is too large");
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }
}
