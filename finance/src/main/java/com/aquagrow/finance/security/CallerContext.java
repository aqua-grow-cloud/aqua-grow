package com.aquagrow.finance.security;

import com.aquagrow.finance.exception.NotAllowedException;

/** The caller of the current request, bound to its thread by {@link CallerFilter}. */
public final class CallerContext {

    private static final ThreadLocal<Caller> CURRENT = new ThreadLocal<>();

    private CallerContext() {
    }

    /** The signed-in caller, or {@code null} at startup and in background work. */
    public static Caller get() {
        return CURRENT.get();
    }

    /** The signed-in caller, for work that cannot be done without one. */
    public static Caller require() {
        Caller caller = CURRENT.get();
        if (caller == null) {
            throw new IllegalStateException("Nobody is signed in");
        }
        return caller;
    }

    /** Refuses a branch: employees, pay and service companies belong to the main account. */
    public static void requireMainAccount() {
        if (require().isBranch()) {
            throw new NotAllowedException("Only the main farm account can do this");
        }
    }

    public static void set(Caller caller) {
        CURRENT.set(caller);
    }

    public static void clear() {
        CURRENT.remove();
    }
}
