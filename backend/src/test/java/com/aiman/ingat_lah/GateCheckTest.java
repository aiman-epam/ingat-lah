package com.aiman.ingat_lah;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.fail;

/** Throwaway: proves that a failing test blocks the merge. This branch must never be merged. */
class GateCheckTest {

    @Test
    void failsOnPurpose() {
        fail("deliberate failure to prove the merge gate");
    }
}
