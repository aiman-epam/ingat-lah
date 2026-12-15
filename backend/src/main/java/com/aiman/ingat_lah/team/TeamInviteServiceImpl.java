package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.OpaqueTokens;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TeamInviteServiceImpl implements TeamInviteService {

    /** One message for an unknown, expired and revoked token, so a valid token cannot be probed. */
    private static final String INVITE_NOT_FOUND_MSG = "Invite not found";

    private final TeamInviteRepository inviteRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository memberRepository;
    private final UserRepository userRepository;
    private final TeamAccess access;
    private final TeamMapper teamMapper;
    private final TeamInviteProperties properties;

    @Override
    @Transactional
    public InviteResponse create(UUID teamId, UUID userId) {
        TeamMember leader = access.leaderForUpdate(teamId, userId);
        Instant now = Instant.now();

        // The old link is revoked and flushed first, so the one-active-invite index never sees two.
        inviteRepository.findByTeamIdAndRevokedAtIsNull(teamId).ifPresent(old -> {
            old.revoke(now);
            inviteRepository.saveAndFlush(old);
        });

        String token = OpaqueTokens.generate();
        TeamInvite invite = TeamInvite.of(leader.getTeam(), leader.getUser(), OpaqueTokens.hash(token), now.plus(properties.ttl()));
        inviteRepository.saveAndFlush(invite);

        log.info("User {} made an invite link for team {}", userId, teamId);
        return new InviteResponse(token, invite.getExpiresAt());
    }

    @Override
    @Transactional
    public void revoke(UUID teamId, UUID userId) {
        access.leaderForUpdate(teamId, userId);
        inviteRepository.findByTeamIdAndRevokedAtIsNull(teamId).ifPresent(invite -> {
            invite.revoke(Instant.now());
            inviteRepository.save(invite);
            log.info("User {} revoked the invite link of team {}", userId, teamId);
        });
    }

    @Override
    @Transactional
    public TeamResponse join(String token, UUID userId) {
        String tokenHash = OpaqueTokens.hash(token);
        UUID teamId = inviteRepository.findOpenTeamId(tokenHash, Instant.now())
                .orElseThrow(() -> new ResourceNotFoundException(INVITE_NOT_FOUND_MSG));

        // The team is locked, then the token is checked again: a leader who revoked it a moment ago holds the same lock.
        Team team = teamRepository.findByIdForUpdate(teamId)
                .orElseThrow(() -> new ResourceNotFoundException(INVITE_NOT_FOUND_MSG));
        inviteRepository.findOpenTeamId(tokenHash, Instant.now())
                .orElseThrow(() -> new ResourceNotFoundException(INVITE_NOT_FOUND_MSG));

        TeamMember membership = memberRepository.findMembership(teamId, userId).orElseGet(() -> {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new UnauthorizedException("User no longer exists"));
            log.info("User {} joined team {}", userId, teamId);
            return memberRepository.saveAndFlush(TeamMember.of(team, user, TeamRole.MEMBER));
        });
        return teamMapper.toResponse(membership);
    }
}
