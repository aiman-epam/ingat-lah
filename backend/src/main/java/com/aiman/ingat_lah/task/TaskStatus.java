package com.aiman.ingat_lah.task;

public enum TaskStatus {
    TODO,
    IN_PROGRESS,
    /** Team tasks only: waiting to be checked. Not finished. */
    IN_REVIEW,
    DONE
}
