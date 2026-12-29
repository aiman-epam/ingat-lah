package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.ResponseUtil;
import com.aiman.ingat_lah.common.openapi.ApiData;
import com.aiman.ingat_lah.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The user is always the authenticated user. A team that is not yours, or is deleted, is a 404. */
@Tag(name = "Teams", description = "Teams and their members. Only members can see a team, and only the leader can manage it.")
@RestController
@RequestMapping("/api/teams")
@RequiredArgsConstructor
public class TeamController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final String FIXED_ORDER = " Pages have one fixed order, so `sort` is a 400.";

    private final TeamService teamService;

    @Operation(summary = "Create a team", description = "You become its leader.")
    @ApiData(value = TeamResponse.class, status = 201)
    @PostMapping
    public ResponseEntity<ResponseUtil> create(
            @Valid @RequestBody CreateTeamRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseUtil.success(teamService.create(request, currentUser.id())));
    }

    @Operation(summary = "List my teams", description = "The teams you belong to, by name." + FIXED_ORDER)
    @ApiData(value = TeamResponse.class, page = true)
    @GetMapping
    public ResponseEntity<ResponseUtil> listMine(
            @ParameterObject @PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(teamService.listMine(pageable, currentUser.id())));
    }

    @Operation(summary = "Get one of my teams")
    @ApiData(TeamResponse.class)
    @GetMapping("/{id}")
    public ResponseEntity<ResponseUtil> get(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(teamService.get(id, currentUser.id())));
    }

    @Operation(summary = "Change the description of a team", description = "Leader only (403 for other members, 404 for someone who is not a member). A blank or missing description clears it.")
    @ApiData(TeamResponse.class)
    @PatchMapping("/{id}")
    public ResponseEntity<ResponseUtil> updateDescription(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTeamRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(teamService.updateDescription(id, request, currentUser.id())));
    }

    @Operation(summary = "List the members of a team", description = "In the order they joined." + FIXED_ORDER)
    @ApiData(value = TeamMemberResponse.class, page = true)
    @GetMapping("/{id}/members")
    public ResponseEntity<ResponseUtil> listMembers(
            @PathVariable UUID id,
            @ParameterObject @PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(teamService.listMembers(id, pageable, currentUser.id())));
    }

    @Operation(summary = "Leave a team", description = "The leader cannot leave: hand over the leadership or delete the team first (409).")
    @ApiData
    @DeleteMapping("/{id}/members/me")
    public ResponseEntity<ResponseUtil> leave(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        teamService.leave(id, currentUser.id());
        return ResponseEntity.ok(ResponseUtil.success());
    }

    @Operation(summary = "Remove a member", description = "Leader only (403 for other members).")
    @ApiData
    @DeleteMapping("/{id}/members/{userId}")
    public ResponseEntity<ResponseUtil> removeMember(
            @PathVariable UUID id,
            @PathVariable UUID userId,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        teamService.removeMember(id, userId, currentUser.id());
        return ResponseEntity.ok(ResponseUtil.success());
    }

    @Operation(summary = "Hand the leadership to a member", description = "Leader only. You become a member, and the team always has one leader.")
    @ApiData
    @PutMapping("/{id}/leader")
    public ResponseEntity<ResponseUtil> handOverLeadership(
            @PathVariable UUID id,
            @Valid @RequestBody HandOverLeaderRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        teamService.handOverLeadership(id, request.userId(), currentUser.id());
        return ResponseEntity.ok(ResponseUtil.success());
    }

    @Operation(summary = "Delete a team", description = "Leader only. A soft delete: members lose access at once.")
    @ApiData
    @DeleteMapping("/{id}")
    public ResponseEntity<ResponseUtil> delete(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        teamService.delete(id, currentUser.id());
        return ResponseEntity.ok(ResponseUtil.success());
    }
}
