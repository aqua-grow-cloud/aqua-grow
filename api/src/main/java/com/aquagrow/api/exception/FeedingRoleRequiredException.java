package com.aquagrow.api.exception;

/** The signed-in user may not draw or give back warehouse feed. */
public class FeedingRoleRequiredException extends RuntimeException {

    public FeedingRoleRequiredException() {
        super("You need a feeding role to use warehouse feed");
    }
}
