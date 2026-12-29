package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.task.TeamTaskUnassigner;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TeamServiceImplTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T08:00:00Z"), ZoneOffset.UTC);

    @Mock
    private TeamRepository teamRepository;

    @Mock
    private TeamMemberRepository memberRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private TeamTaskUnassigner taskUnassigner;

    private TeamServiceImpl teamService;

    private Team team;
    private User leaderUser;
    private User memberUser;
    private TeamMember leader;
    private TeamMember member;

    @BeforeEach
    void setUp() {
        teamService = new TeamServiceImpl(teamRepository, memberRepository, userRepository, taskUnassigner,
                new TeamAccess(teamRepository, memberRepository), new TeamMapperImpl(), CLOCK);
        team = new Team();
        team.setName("Kancil");
        leaderUser = user("Leader");
        memberUser = user("Member");
        leader = TeamMember.of(team, leaderUser, TeamRole.LEADER);
        member = TeamMember.of(team, memberUser, TeamRole.MEMBER);
        lenient().when(teamRepository.findByIdForUpdate(team.getId())).thenReturn(Optional.of(team));
    }

    @Test
    void create_makesTheCreatorTheLeader_andTrimsTheName() {
        when(userRepository.findById(leaderUser.getId())).thenReturn(Optional.of(leaderUser));
        when(memberRepository.saveAndFlush(any(TeamMember.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TeamResponse response = teamService.create(new CreateTeamRequest("  Project Kancil  ", null), leaderUser.getId());

        assertThat(response.name()).isEqualTo("Project Kancil");
        assertThat(response.role()).isEqualTo(TeamRole.LEADER);
        ArgumentCaptor<TeamMember> saved = ArgumentCaptor.forClass(TeamMember.class);
        verify(memberRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getUser()).isSameAs(leaderUser);
        assertThat(saved.getValue().isLeader()).isTrue();
    }

    @Test
    void get_forANonMember_isNotFound() {
        UUID stranger = UUID.randomUUID();
        when(memberRepository.findMembership(team.getId(), stranger)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> teamService.get(team.getId(), stranger))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void get_showsTheCallersOwnRole() {
        asMember();

        assertThat(teamService.get(team.getId(), memberUser.getId()).role()).isEqualTo(TeamRole.MEMBER);
    }

    @Test
    void leave_asAMember_removesTheMembership() {
        asMember();

        teamService.leave(team.getId(), memberUser.getId());

        verify(memberRepository).delete(member);
        verify(taskUnassigner).unassignAll(team.getId(), memberUser.getId(), memberUser.getId(), CLOCK.instant());
    }

    @Test
    void leave_asTheLeader_isAConflict_andRemovesNothing() {
        asLeader();

        assertThatThrownBy(() -> teamService.leave(team.getId(), leaderUser.getId()))
                .isInstanceOf(ConflictException.class);
        verify(memberRepository, never()).delete(any());
    }

    @Test
    void removeMember_asTheLeader_removesThem() {
        asLeader();
        asMember();

        teamService.removeMember(team.getId(), memberUser.getId(), leaderUser.getId());

        verify(memberRepository).delete(member);
        verify(taskUnassigner).unassignAll(team.getId(), memberUser.getId(), leaderUser.getId(), CLOCK.instant());
    }

    @Test
    void removeMember_asAMember_isForbidden() {
        asMember();

        assertThatThrownBy(() -> teamService.removeMember(team.getId(), leaderUser.getId(), memberUser.getId()))
                .isInstanceOf(ForbiddenException.class);
        verify(memberRepository, never()).delete(any());
    }

    @Test
    void removeMember_theLeaderThemselves_isABadRequest() {
        asLeader();

        assertThatThrownBy(() -> teamService.removeMember(team.getId(), leaderUser.getId(), leaderUser.getId()))
                .isInstanceOf(BadRequestException.class);
        verify(memberRepository, never()).delete(any());
    }

    @Test
    void removeMember_someoneWhoIsNotInTheTeam_isNotFound() {
        asLeader();
        UUID stranger = UUID.randomUUID();
        when(memberRepository.findMembership(team.getId(), stranger)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> teamService.removeMember(team.getId(), stranger, leaderUser.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void handOver_swapsTheRoles_andDemotesTheOldLeaderFirst() {
        asLeader();
        asMember();

        teamService.handOverLeadership(team.getId(), memberUser.getId(), leaderUser.getId());

        assertThat(leader.getRole()).isEqualTo(TeamRole.MEMBER);
        assertThat(member.getRole()).isEqualTo(TeamRole.LEADER);
        InOrder order = inOrder(memberRepository);
        order.verify(memberRepository).saveAndFlush(leader);
        order.verify(memberRepository).saveAndFlush(member);
    }

    @Test
    void handOver_asAMember_isForbidden_andChangesNothing() {
        asMember();

        assertThatThrownBy(() -> teamService.handOverLeadership(team.getId(), memberUser.getId(), memberUser.getId()))
                .isInstanceOf(ForbiddenException.class);
        assertThat(member.getRole()).isEqualTo(TeamRole.MEMBER);
    }

    @Test
    void handOver_toYourself_isABadRequest() {
        asLeader();

        assertThatThrownBy(() -> teamService.handOverLeadership(team.getId(), leaderUser.getId(), leaderUser.getId()))
                .isInstanceOf(BadRequestException.class);
        assertThat(leader.getRole()).isEqualTo(TeamRole.LEADER);
    }

    @Test
    void handOver_toSomeoneWhoIsNotAMember_isNotFound_andTheLeaderStaysLeader() {
        asLeader();
        UUID stranger = UUID.randomUUID();
        when(memberRepository.findMembership(team.getId(), stranger)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> teamService.handOverLeadership(team.getId(), stranger, leaderUser.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(leader.getRole()).isEqualTo(TeamRole.LEADER);
    }

    @Test
    void delete_asTheLeader_marksTheTeamDeleted() {
        asLeader();

        teamService.delete(team.getId(), leaderUser.getId());

        assertThat(team.getDeletedAt()).isEqualTo(CLOCK.instant());
        verify(teamRepository).save(team);
    }

    @Test
    void delete_asAMember_isForbidden_andTheTeamStays() {
        asMember();

        assertThatThrownBy(() -> teamService.delete(team.getId(), memberUser.getId()))
                .isInstanceOf(ForbiddenException.class);
        assertThat(team.getDeletedAt()).isNull();
    }

    @Test
    void everyChangeToTheMembers_locksTheTeamBeforeReadingTheRole() {
        asLeader();
        asMember();

        teamService.removeMember(team.getId(), memberUser.getId(), leaderUser.getId());

        InOrder order = inOrder(teamRepository, memberRepository);
        order.verify(teamRepository).findByIdForUpdate(team.getId());
        order.verify(memberRepository).findMembership(team.getId(), leaderUser.getId());
    }

    @Test
    void delete_ofATeamThatIsGone_isNotFound() {
        when(teamRepository.findByIdForUpdate(team.getId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> teamService.delete(team.getId(), leaderUser.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(memberRepository, never()).findMembership(any(), any());
    }

    @Test
    void listMine_withASortParameter_isABadRequest() {
        assertThatThrownBy(() -> teamService.listMine(PageRequest.of(0, 10, Sort.by("name")), leaderUser.getId()))
                .isInstanceOf(BadRequestException.class);
        verify(memberRepository, never()).findMine(any(), any());
    }

    private void asLeader() {
        when(memberRepository.findMembership(team.getId(), leaderUser.getId())).thenReturn(Optional.of(leader));
    }

    private void asMember() {
        when(memberRepository.findMembership(team.getId(), memberUser.getId())).thenReturn(Optional.of(member));
    }

    private static User user(String name) {
        User user = new User();
        user.setFullName(name);
        user.setEmail(name.toLowerCase() + "@example.com");
        return user;
    }
}
