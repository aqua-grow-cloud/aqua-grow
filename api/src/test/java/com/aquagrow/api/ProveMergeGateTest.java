package com.aquagrow.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.fail;

/** Deliberately failing: proves a red `ci` check blocks merging. Never merge this. */
class ProveMergeGateTest {
    @Test
    void failsOnPurpose() {
        fail("merge gate check");
    }
}
