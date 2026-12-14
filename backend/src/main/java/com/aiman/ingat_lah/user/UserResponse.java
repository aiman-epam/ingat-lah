package com.aiman.ingat_lah.user;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

public record UserResponse(
        @Schema(example = "0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b") UUID id,
        @Schema(example = "aiman@example.com") String email,
        @Schema(example = "Aiman Razak") String fullName,
        @Schema(example = "2026-12-10T02:15:00Z") Instant createdAt
) {
}
