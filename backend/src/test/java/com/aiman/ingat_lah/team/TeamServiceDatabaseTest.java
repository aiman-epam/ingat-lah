package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.ClockConfig;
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
        teamId = teamService.create(new CreateTeamRequest("Kancil"), leader.getId()).id();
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

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName(name);
        return userRepository.saveAndFlush(user);
    }
}
