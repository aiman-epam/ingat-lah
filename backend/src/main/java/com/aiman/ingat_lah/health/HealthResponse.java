package com.aiman.ingat_lah.health;

import io.swagger.v3.oas.annotations.media.Schema;

public record HealthResponse(@Schema(example = "UP") String status, @Schema(example = "UP") String database) {

    public static final String UP = "UP";
    public static final String DOWN = "DOWN";
}
