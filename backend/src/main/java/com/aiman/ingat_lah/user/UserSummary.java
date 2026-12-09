package com.aiman.ingat_lah.user;

import java.util.UUID;

/** Public view of a user inside other resources (e.g. a task's owner). Only id and name, never email or password. */
public record UserSummary(UUID id, String fullName) {
}
