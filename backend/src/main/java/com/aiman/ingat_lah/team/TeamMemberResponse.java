package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.user.UserSummary;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

public record TeamMemberResponse(
        UserSummary user,
        @Schema(example = "MEMBER") TeamRole role,
        @Schema(example = "2026-12-15T09:30:00Z") Instant joinedAt
) {
}
