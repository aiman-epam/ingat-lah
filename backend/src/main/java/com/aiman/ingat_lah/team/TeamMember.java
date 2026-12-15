package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.BaseEntity;
import com.aiman.ingat_lah.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;

/** {@code createdAt} is when the user joined. The one-leader rule is also a partial unique index in the database. */
@Getter
@Setter
@Entity
@Table(name = "team_members")
@DynamicUpdate
public class TeamMember extends BaseEntity {

    @Setter(AccessLevel.NONE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_id", nullable = false, updatable = false)
    private Team team;

    @Setter(AccessLevel.NONE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 10)
    private TeamRole role;

    public static TeamMember of(Team team, User user, TeamRole role) {
        TeamMember member = new TeamMember();
        member.team = team;
        member.user = user;
        member.role = role;
        return member;
    }

    public boolean isLeader() {
        return role == TeamRole.LEADER;
    }
}
