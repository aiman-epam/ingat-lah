package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The membership query decides who can reach a team, and the database holds the one-leader rule. Real PostgreSQL. */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class TeamRepositoryTest {

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private TeamMemberRepository memberRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    private User leaderUser;
    private User memberUser;
    private User stranger;
    private Team team;

    @BeforeEach
    void setUp() {
        leaderUser = user("Leader");
        memberUser = user("Member");
        stranger = user("Stranger");
        team = team("Kancil");
        memberRepository.saveAndFlush(TeamMember.of(team, leaderUser, TeamRole.LEADER));
        memberRepository.saveAndFlush(TeamMember.of(team, memberUser, TeamRole.MEMBER));
        entityManager.clear();
    }

    @Test
    void findMembership_findsAMember_withTeamAndUserLoaded() {
        TeamMember found = memberRepository.findMembership(team.getId(), memberUser.getId()).orElseThrow();
        entityManager.clear();

        assertThat(found.getRole()).isEqualTo(TeamRole.MEMBER);
        assertThat(found.getTeam().getName()).isEqualTo("Kancil");
        assertThat(found.getUser().getFullName()).isEqualTo("Member");
    }

    @Test
    void findMembership_forANonMember_isEmpty() {
        assertThat(memberRepository.findMembership(team.getId(), stranger.getId())).isEmpty();
    }

    @Test
    void findMembership_forADeletedTeam_isEmpty_evenForTheLeader() {
        team = teamRepository.findById(team.getId()).orElseThrow();
        team.markDeleted(Instant.now());
        teamRepository.saveAndFlush(team);
        entityManager.clear();

        assertThat(memberRepository.findMembership(team.getId(), leaderUser.getId())).isEmpty();
    }

    @Test
    void findMine_listsOnlyLiveTeamsOfTheUser_andCountsThemTheSameWay() {
        Team deleted = team("Gone");
        memberRepository.saveAndFlush(TeamMember.of(deleted, memberUser, TeamRole.LEADER));
        deleted.markDeleted(Instant.now());
        teamRepository.saveAndFlush(deleted);
        entityManager.clear();

        Page<TeamMember> mine = memberRepository.findMine(memberUser.getId(), PageRequest.of(0, 10, Sort.by("team.name", "id")));

        assertThat(mine.getContent()).extracting(m -> m.getTeam().getName()).containsExactly("Kancil");
        assertThat(mine.getTotalElements()).isEqualTo(1);
    }

    @Test
    void anAccidentalRepositoryDelete_softDeletesTheTeam_andMovesUpdatedAtWithDeletedAt() {
        // The test runs in one transaction, and now() is its start. Put updated_at back so a change is visible.
        entityManager.createNativeQuery("update teams set updated_at = updated_at - interval '1 hour' where id = ?1")
                .setParameter(1, team.getId()).executeUpdate();
        entityManager.clear();
        Instant before = (Instant) entityManager.createNativeQuery("select updated_at from teams where id = ?1", Instant.class)
                .setParameter(1, team.getId()).getSingleResult();

        teamRepository.delete(teamRepository.findById(team.getId()).orElseThrow());
        teamRepository.flush();
        entityManager.clear();

        assertThat(teamRepository.findById(team.getId())).as("hidden from queries").isEmpty();
        Object[] row = (Object[]) entityManager.createNativeQuery(
                        "select deleted_at, updated_at from teams where id = ?1", Object[].class)
                .setParameter(1, team.getId()).getSingleResult();
        Instant deletedAt = (Instant) row[0];
        Instant updatedAt = (Instant) row[1];
        assertThat(deletedAt).as("the row is kept and marked deleted").isNotNull();
        assertThat(updatedAt).as("a delete is a change").isAfter(before).isEqualTo(deletedAt);
    }

    @Test
    void aSecondLeader_isRejectedByTheDatabase() {
        User third = user("Third");

        assertThatThrownBy(() -> memberRepository.saveAndFlush(TeamMember.of(team, third, TeamRole.LEADER)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_team_members_one_leader");
    }

    @Test
    void theSameUserTwice_isRejectedByTheDatabase() {
        assertThatThrownBy(() -> memberRepository.saveAndFlush(TeamMember.of(team, memberUser, TeamRole.MEMBER)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_team_members_team_user");
    }

    @Test
    void twoTeamsMayEachHaveALeader() {
        Team other = team("Other");

        memberRepository.saveAndFlush(TeamMember.of(other, leaderUser, TeamRole.LEADER));

        assertThat(memberRepository.findMembership(other.getId(), leaderUser.getId())).isPresent();
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName(name);
        return userRepository.saveAndFlush(user);
    }

    private Team team(String name) {
        Team created = new Team();
        created.setName(name);
        return teamRepository.saveAndFlush(created);
    }
}
