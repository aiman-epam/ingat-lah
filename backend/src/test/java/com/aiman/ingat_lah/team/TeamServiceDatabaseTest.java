package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.ClockConfig;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.task.TaskHistoryRecorder;
import com.aiman.ingat_lah.task.TeamTaskUnassigner;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The team rules against a real PostgreSQL, with the real one-leader index. Each test rolls back. */
@DataJpaTest
@Import({TestcontainersConfiguration.class, ClockConfig.class, TeamServiceImpl.class, TeamAccess.class, TeamTaskUnassigner.class, TaskHistoryRecorder.class, TeamMapperImpl.class})
class TeamServiceDatabaseTest {

    @Autowired
    private TeamServiceImpl teamService;

    @Autowired
    private TeamMemberRepository memberRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    private User leader;
    private User member;
    private UUID teamId;

    @BeforeEach
    void setUp() {
        leader = user("Leader");
        member = user("Member");
        teamId = teamService.create(new CreateTeamRequest("Kancil", null), leader.getId()).id();
        memberRepository.saveAndFlush(TeamMember.of(entityManager.find(Team.class, teamId), member, TeamRole.MEMBER));
        entityManager.clear();
    }

    @Test
    void handOver_leavesExactlyOneLeader_theNewOne() {
        teamService.handOverLeadership(teamId, member.getId(), leader.getId());
        entityManager.clear();

        assertThat(teamService.get(teamId, member.getId()).role()).isEqualTo(TeamRole.LEADER);
        assertThat(teamService.get(teamId, leader.getId()).role()).isEqualTo(TeamRole.MEMBER);
        assertThat(entityManager.createQuery("select count(m) from TeamMember m where m.role = 'LEADER' and m.team.id = :id", Long.class)
                .setParameter("id", teamId).getSingleResult()).isEqualTo(1);
    }

    @Test
    void afterAHandOver_theOldLeaderCanLeave_andThenCannotSeeTheTeam() {
        teamService.handOverLeadership(teamId, member.getId(), leader.getId());
        entityManager.clear();

        teamService.leave(teamId, leader.getId());
        entityManager.flush();

        assertThatThrownBy(() -> teamService.get(teamId, leader.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(teamService.get(teamId, member.getId()).role()).isEqualTo(TeamRole.LEADER);
    }

    @Test
    void removedMember_cannotSeeTheTeam() {
        teamService.removeMember(teamId, member.getId(), leader.getId());
        entityManager.flush();

        assertThatThrownBy(() -> teamService.get(teamId, member.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deletedTeam_isGoneForEveryone_andFromTheLists() {
        teamService.delete(teamId, leader.getId());
        entityManager.flush();
        entityManager.clear();

        assertThatThrownBy(() -> teamService.get(teamId, leader.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> teamService.get(teamId, member.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(teamService.listMine(org.springframework.data.domain.PageRequest.of(0, 10), member.getId()).totalElements()).isZero();
    }

    @Test
    void create_keepsADescription_andTreatsABlankOneAsNone() {
        UUID withText = teamService.create(new CreateTeamRequest("A", "  We ship things  "), leader.getId()).id();
        UUID blank = teamService.create(new CreateTeamRequest("B", "   "), leader.getId()).id();
        UUID none = teamService.create(new CreateTeamRequest("C", null), leader.getId()).id();
        entityManager.flush();
        entityManager.clear();

        assertThat(teamService.get(withText, leader.getId()).description()).isEqualTo("We ship things");
        assertThat(teamService.get(blank, leader.getId()).description()).isNull();
        assertThat(teamService.get(none, leader.getId()).description()).isNull();
    }

    @Test
    void theLeaderSetsAndClearsTheDescription_aMemberGets403_anOutsiderGets404() {
        TeamResponse set = teamService.updateDescription(teamId, new UpdateTeamRequest("Hello"), leader.getId());
        entityManager.flush();
        entityManager.clear();
        assertThat(set.description()).isEqualTo("Hello");
        assertThat(teamService.get(teamId, member.getId()).description()).isEqualTo("Hello");

        assertThatThrownBy(() -> teamService.updateDescription(teamId, new UpdateTeamRequest("Mine now"), member.getId()))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> teamService.updateDescription(teamId, new UpdateTeamRequest("Hi"), user("Outsider").getId()))
                .isInstanceOf(ResourceNotFoundException.class);

        teamService.updateDescription(teamId, new UpdateTeamRequest("  "), leader.getId());
        entityManager.flush();
        entityManager.clear();
        assertThat(teamService.get(teamId, member.getId()).description()).isNull();
    }

    @Test
    void aLeaderWhoJustHandedOver_cannotChangeTheDescription() {
        teamService.handOverLeadership(teamId, member.getId(), leader.getId());
        entityManager.clear();

        assertThatThrownBy(() -> teamService.updateDescription(teamId, new UpdateTeamRequest("Still me"), leader.getId()))
                .isInstanceOf(ForbiddenException.class);
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName(name);
        return userRepository.saveAndFlush(user);
    }
}
