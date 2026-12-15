package com.aiman.ingat_lah.team;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/** The only time the token is shown. The client builds the link from it. */
public record InviteResponse(
        @Schema(description = "Shown once. Only its hash is stored", example = "q8Zk3vN1xP0aT7yWmB5dJ2hR9cLfUeGs4oIiHnVtXwA") String token,
        @Schema(example = "2026-12-22T08:00:00Z") Instant expiresAt
) {
    @Override
    public String toString() {
        return "InviteResponse[expiresAt=" + expiresAt + "]";
    }
}
