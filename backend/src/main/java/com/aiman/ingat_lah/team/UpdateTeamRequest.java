package com.aiman.ingat_lah.team;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** The leader changes the description. A missing or blank one clears it. */
public record UpdateTeamRequest(
        @Schema(description = "Blank or missing clears it", example = "The team that ships the kancil app", nullable = true) @Size(max = 500) String description
) {
}
