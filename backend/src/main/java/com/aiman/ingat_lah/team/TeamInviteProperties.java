package com.aiman.ingat_lah.team;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/** @param ttl how long a new invite link works */
@Validated
@ConfigurationProperties(prefix = "app.team-invite")
public record TeamInviteProperties(@NotNull Duration ttl) {
}
