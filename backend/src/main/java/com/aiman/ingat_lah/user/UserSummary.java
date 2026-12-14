package com.aiman.ingat_lah.user;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/** Public view of a user inside other resources (e.g. a task's owner). Only id and name, never email or password. */
public record UserSummary(@Schema(example = "0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b") UUID id, @Schema(example = "Aiman Razak") String fullName) {
}
