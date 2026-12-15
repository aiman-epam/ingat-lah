package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.ResponseUtil;
import com.aiman.ingat_lah.common.openapi.ApiData;
import com.aiman.ingat_lah.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The token goes in the body, not in the URL, so it stays out of access logs. */
@Tag(name = "Team invites", description = "One invite link per team. The leader makes or revokes it, and anyone logged in can join with it.")
@RestController
@RequestMapping("/api/teams")
@RequiredArgsConstructor
public class TeamInviteController {

    private final TeamInviteService inviteService;

    @Operation(summary = "Make an invite link", description = "Leader only (403 for other members). The token is shown once, and the link it opens lasts 7 days. A new link kills the old one.")
    @ApiData(value = InviteResponse.class, status = 201)
    @PostMapping("/{id}/invite")
    public ResponseEntity<ResponseUtil> create(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseUtil.success(inviteService.create(id, currentUser.id())));
    }

    @Operation(summary = "Revoke the invite link", description = "Leader only. Revoking when there is no active link changes nothing.")
    @ApiData
    @DeleteMapping("/{id}/invite")
    public ResponseEntity<ResponseUtil> revoke(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        inviteService.revoke(id, currentUser.id());
        return ResponseEntity.ok(ResponseUtil.success());
    }

    @Operation(summary = "Join a team with an invite token", description = "Returns the team with your role. Joining again changes nothing. An unknown, expired or revoked token is a 404.")
    @ApiData(TeamResponse.class)
    @PostMapping("/join")
    public ResponseEntity<ResponseUtil> join(
            @Valid @RequestBody JoinTeamRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(inviteService.join(request.token(), currentUser.id())));
    }
}
