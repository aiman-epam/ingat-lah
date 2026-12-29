package com.aiman.ingat_lah.team;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

public record TeamResponse(
        @Schema(example = "0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b") UUID id,
        @Schema(example = "Project Kancil") String name,
        @Schema(description = "Null when there is none", example = "The team that ships the kancil app", nullable = true) String description,
        @Schema(description = "Your role in this team", example = "LEADER") TeamRole role,
        @Schema(example = "2026-12-15T08:00:00Z") Instant createdAt
) {
}
