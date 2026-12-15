package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.PageResponse;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TeamServiceImpl implements TeamService {

    private static final String TEAM_NOT_FOUND_MSG = "Team not found";
    private static final String LEADER_ONLY_MSG = "Only the team leader can do this";

    private final TeamRepository teamRepository;
    private final TeamMemberRepository memberRepository;
    private final UserRepository userRepository;
    private final TeamMapper teamMapper;

    @Override
    @Transactional
    public TeamResponse create(CreateTeamRequest request, UUID userId) {
        User creator = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("User no longer exists"));

        Team team = new Team();
        team.setName(request.name().trim());
        teamRepository.save(team);
        TeamMember leader = memberRepository.saveAndFlush(TeamMember.of(team, creator, TeamRole.LEADER));

        log.info("User {} created team {}", userId, team.getId());
        return teamMapper.toResponse(leader);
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
        return teamMapper.toResponse(findMembership(teamId, userId));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TeamMemberResponse> listMembers(UUID teamId, Pageable pageable, UUID userId) {
        findMembership(teamId, userId);
        Pageable sorted = fixedOrder(pageable, Sort.by("createdAt", "id"));
        return PageResponse.of(memberRepository.findByTeamId(teamId, sorted).map(teamMapper::toMemberResponse));
    }

    @Override
    @Transactional
    public void leave(UUID teamId, UUID userId) {
        TeamMember membership = findMembershipForUpdate(teamId, userId);
        if (membership.isLeader()) {
            throw new ConflictException("The leader cannot leave. Hand over the leadership or delete the team");
        }
        memberRepository.delete(membership);
        log.info("User {} left team {}", userId, teamId);
    }

    @Override
    @Transactional
    public void removeMember(UUID teamId, UUID memberUserId, UUID userId) {
        requireLeader(findMembershipForUpdate(teamId, userId));
        if (memberUserId.equals(userId)) {
            throw new BadRequestException("The leader cannot remove themselves. Hand over the leadership or delete the team");
        }
        TeamMember target = memberRepository.findMembership(teamId, memberUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found"));
        memberRepository.delete(target);
        log.info("User {} removed user {} from team {}", userId, memberUserId, teamId);
    }

    @Override
    @Transactional
    public void handOverLeadership(UUID teamId, UUID newLeaderId, UUID userId) {
        TeamMember current = findMembershipForUpdate(teamId, userId);
        requireLeader(current);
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
        TeamMember membership = findMembershipForUpdate(teamId, userId);
        requireLeader(membership);
        membership.getTeam().markDeleted(Instant.now());
        teamRepository.save(membership.getTeam());
        log.info("User {} deleted team {}", userId, teamId);
    }

    /** The only way to reach a team: you are a member of it and it is not deleted. Anyone else gets the same 404. */
    private TeamMember findMembership(UUID teamId, UUID userId) {
        return memberRepository.findMembership(teamId, userId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_NOT_FOUND_MSG));
    }

    /**
     * For every change to a team's members: the team row is locked first, then the membership is read. A request that
     * waits for the lock reads the role after the other one has committed, so a leader who just handed over cannot
     * still act as the leader. Reads the role after the lock, never before.
     */
    private TeamMember findMembershipForUpdate(UUID teamId, UUID userId) {
        teamRepository.findByIdForUpdate(teamId).orElseThrow(() -> new ResourceNotFoundException(TEAM_NOT_FOUND_MSG));
        return findMembership(teamId, userId);
    }

    private static void requireLeader(TeamMember membership) {
        if (!membership.isLeader()) {
            throw new ForbiddenException(LEADER_ONLY_MSG);
        }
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
