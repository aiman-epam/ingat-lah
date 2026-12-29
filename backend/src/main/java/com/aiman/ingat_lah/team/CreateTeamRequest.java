package com.aiman.ingat_lah.team;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The creator becomes the leader, taken from the JWT. */
public record CreateTeamRequest(
        @Schema(description = "Not unique. Two teams can share a name", example = "Project Kancil") @NotBlank @Size(max = 100) String name,
        @Schema(description = "Optional. Blank is the same as none", example = "The team that ships the kancil app", nullable = true) @Size(max = 500) String description
) {

    public CreateTeamRequest(String name) {
        this(name, null);
    }
}
