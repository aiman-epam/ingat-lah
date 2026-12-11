package com.aiman.ingat_lah.auth.refresh;

public enum RevocationReason {
    /** Replaced by a newer token in the same family (normal refresh). */
    ROTATED,
    /** The user logged out. */
    LOGOUT,
    /** An already rotated token was presented again, so the family is treated as stolen. */
    REUSE_DETECTED
}
