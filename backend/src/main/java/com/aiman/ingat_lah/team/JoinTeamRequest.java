package com.aiman.ingat_lah.team;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record JoinTeamRequest(
        @Schema(description = "The token from the invite link", example = "q8Zk3vN1xP0aT7yWmB5dJ2hR9cLfUeGs4oIiHnVtXwA") @NotBlank @Size(max = 200) String token
) {
    @Override
    public String toString() {
        return "JoinTeamRequest[token=***]";
    }
}
