package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.exception.BadRequestException;

import java.util.Locale;

/** Which finished tasks the history shows. */
public enum HistoryScope {
    ALL, PERSONAL, TEAM;

    /** A null or blank value is {@link #ALL}. Case does not matter. Anything else is a 400. */
    public static HistoryScope parse(String value) {
        if (value == null || value.isBlank()) {
            return ALL;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("scope must be all, personal or team");
        }
    }
}
