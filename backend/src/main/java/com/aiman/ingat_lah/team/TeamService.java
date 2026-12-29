package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.PageResponse;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface TeamService {

    TeamResponse create(CreateTeamRequest request, UUID userId);

    TeamResponse updateDescription(UUID teamId, UpdateTeamRequest request, UUID userId);

    PageResponse<TeamResponse> listMine(Pageable pageable, UUID userId);

    TeamResponse get(UUID teamId, UUID userId);

    PageResponse<TeamMemberResponse> listMembers(UUID teamId, Pageable pageable, UUID userId);

    void leave(UUID teamId, UUID userId);

    void removeMember(UUID teamId, UUID memberUserId, UUID userId);

    void handOverLeadership(UUID teamId, UUID newLeaderId, UUID userId);

    void delete(UUID teamId, UUID userId);
}
