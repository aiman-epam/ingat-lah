package com.aiman.ingat_lah.team;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface TeamMemberRepository extends JpaRepository<TeamMember, UUID> {

    /**
     * The access rule for a team: the user is a member of a team that is not deleted. Only
     * {@code TeamServiceImpl#findMembership} calls this. The join to {@code Team} applies its {@code @SQLRestriction},
     * so a deleted team has no members as far as this query is concerned.
     */
    @Query("select m from TeamMember m join fetch m.team join fetch m.user where m.team.id = :teamId and m.user.id = :userId")
    Optional<TeamMember> findMembership(UUID teamId, UUID userId);

    @Query(value = "select m from TeamMember m join fetch m.team where m.user.id = :userId",
            countQuery = "select count(m) from TeamMember m join m.team where m.user.id = :userId")
    Page<TeamMember> findMine(UUID userId, Pageable pageable);

    @EntityGraph(attributePaths = "user")
    Page<TeamMember> findByTeamId(UUID teamId, Pageable pageable);
}
