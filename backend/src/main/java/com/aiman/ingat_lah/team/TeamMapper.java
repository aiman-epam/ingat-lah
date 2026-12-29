package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserSummary;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface TeamMapper {

    /** The team as one of its members sees it: the role is theirs. */
    @Mapping(target = "id", source = "team.id")
    @Mapping(target = "name", source = "team.name")
    @Mapping(target = "description", source = "team.description")
    @Mapping(target = "createdAt", source = "team.createdAt")
    TeamResponse toResponse(TeamMember membership);

    @Mapping(target = "joinedAt", source = "createdAt")
    TeamMemberResponse toMemberResponse(TeamMember member);

    UserSummary toSummary(User user);
}
