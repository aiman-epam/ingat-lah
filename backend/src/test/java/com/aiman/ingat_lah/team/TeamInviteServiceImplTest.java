package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.OpaqueTokens;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TeamInviteServiceImplTest {

    @Mock
    private TeamInviteRepository inviteRepository;

    @Mock
    private TeamRepository teamRepository;

    @Mock
    private TeamMemberRepository memberRepository;

    @Mock
    private UserRepository userRepository;

    private TeamInviteServiceImpl inviteService;

    private Team team;
    private User leaderUser;
    private User joiner;
    private TeamMember leader;

    @BeforeEach
    void setUp() {
        inviteService = new TeamInviteServiceImpl(inviteRepository, teamRepository, memberRepository, userRepository,
                new TeamAccess(teamRepository, memberRepository), new TeamMapperImpl(), new TeamInviteProperties(Duration.ofDays(7)));
        team = new Team();
        team.setName("Kancil");
        leaderUser = user("Leader");
        joiner = user("Joiner");
        leader = TeamMember.of(team, leaderUser, TeamRole.LEADER);
        lenient().when(teamRepository.findByIdForUpdate(team.getId())).thenReturn(Optional.of(team));
    }

    @Test
    void create_storesOnlyTheHash_andExpiresAfterTheTtl() {
        asLeader();
        Instant before = Instant.now();

        InviteResponse response = inviteService.create(team.getId(), leaderUser.getId());

        ArgumentCaptor<TeamInvite> saved = ArgumentCaptor.forClass(TeamInvite.class);
        verify(inviteRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getTokenHash()).isEqualTo(OpaqueTokens.hash(response.token())).isNotEqualTo(response.token());
        assertThat(response.expiresAt()).isBetween(before.plus(Duration.ofDays(7)), Instant.now().plus(Duration.ofDays(7)));
        assertThat(saved.getValue().getCreatedBy()).isSameAs(leaderUser);
    }

    @Test
    void create_revokesTheOldLinkAndFlushesItBeforeTheNewOneIsSaved() {
        asLeader();
        TeamInvite old = TeamInvite.of(team, leaderUser, "oldhash", Instant.now().plus(Duration.ofDays(1)));
        when(inviteRepository.findByTeamIdAndRevokedAtIsNull(team.getId())).thenReturn(Optional.of(old));

        inviteService.create(team.getId(), leaderUser.getId());

        assertThat(old.getRevokedAt()).isNotNull();
        InOrder order = inOrder(inviteRepository);
        order.verify(inviteRepository).saveAndFlush(old);
        order.verify(inviteRepository).saveAndFlush(any(TeamInvite.class));
    }

    @Test
    void create_asAMember_isForbidden() {
        TeamMember member = TeamMember.of(team, joiner, TeamRole.MEMBER);
        when(memberRepository.findMembership(team.getId(), joiner.getId())).thenReturn(Optional.of(member));

        assertThatThrownBy(() -> inviteService.create(team.getId(), joiner.getId())).isInstanceOf(ForbiddenException.class);
        verify(inviteRepository, never()).saveAndFlush(any());
    }

    @Test
    void create_asANonMember_isNotFound() {
        when(memberRepository.findMembership(team.getId(), joiner.getId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inviteService.create(team.getId(), joiner.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void revoke_revokesTheActiveLink() {
        asLeader();
        TeamInvite active = TeamInvite.of(team, leaderUser, "hash", Instant.now().plus(Duration.ofDays(1)));
        when(inviteRepository.findByTeamIdAndRevokedAtIsNull(team.getId())).thenReturn(Optional.of(active));

        inviteService.revoke(team.getId(), leaderUser.getId());

        assertThat(active.getRevokedAt()).isNotNull();
        verify(inviteRepository).save(active);
    }

    @Test
    void revoke_withNoActiveLink_changesNothing() {
        asLeader();
        when(inviteRepository.findByTeamIdAndRevokedAtIsNull(team.getId())).thenReturn(Optional.empty());

        inviteService.revoke(team.getId(), leaderUser.getId());

        verify(inviteRepository, never()).save(any());
    }

    @Test
    void join_withAValidToken_addsTheUserAsAMember() {
        openToken("secret");
        when(memberRepository.findMembership(team.getId(), joiner.getId())).thenReturn(Optional.empty());
        when(userRepository.findById(joiner.getId())).thenReturn(Optional.of(joiner));
        when(memberRepository.saveAndFlush(any(TeamMember.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TeamResponse response = inviteService.join("secret", joiner.getId());

        assertThat(response.role()).isEqualTo(TeamRole.MEMBER);
        assertThat(response.name()).isEqualTo("Kancil");
    }

    @Test
    void join_whenAlreadyAMember_changesNothing_andKeepsTheRole() {
        openToken("secret");
        when(memberRepository.findMembership(team.getId(), leaderUser.getId())).thenReturn(Optional.of(leader));

        TeamResponse response = inviteService.join("secret", leaderUser.getId());

        assertThat(response.role()).isEqualTo(TeamRole.LEADER);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void join_withAnUnknownExpiredOrRevokedToken_isNotFound() {
        when(inviteRepository.findOpenTeamId(eq(OpaqueTokens.hash("nope")), any(Instant.class))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inviteService.join("nope", joiner.getId())).isInstanceOf(ResourceNotFoundException.class);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void join_whenTheTokenIsRevokedWhileWaitingForTheTeamLock_isNotFound() {
        String hash = OpaqueTokens.hash("secret");
        when(inviteRepository.findOpenTeamId(eq(hash), any(Instant.class)))
                .thenReturn(Optional.of(team.getId()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> inviteService.join("secret", joiner.getId())).isInstanceOf(ResourceNotFoundException.class);

        InOrder order = inOrder(inviteRepository, teamRepository);
        order.verify(inviteRepository).findOpenTeamId(eq(hash), any(Instant.class));
        order.verify(teamRepository).findByIdForUpdate(team.getId());
        order.verify(inviteRepository).findOpenTeamId(eq(hash), any(Instant.class));
        verify(memberRepository, never()).saveAndFlush(any());
    }

    private void asLeader() {
        when(memberRepository.findMembership(team.getId(), leaderUser.getId())).thenReturn(Optional.of(leader));
    }

    private void openToken(String token) {
        when(inviteRepository.findOpenTeamId(eq(OpaqueTokens.hash(token)), any(Instant.class))).thenReturn(Optional.of(team.getId()));
    }

    private static User user(String name) {
        User user = new User();
        user.setFullName(name);
        user.setEmail(name.toLowerCase() + "@example.com");
        return user;
    }
}
