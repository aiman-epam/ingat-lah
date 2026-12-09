package com.aiman.ingat_lah.health;

public record HealthResponse(String status, String database) {

    public static final String UP = "UP";
    public static final String DOWN = "DOWN";
}
