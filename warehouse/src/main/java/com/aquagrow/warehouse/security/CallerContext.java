package com.aquagrow.warehouse.security;

/** The caller of the current request, bound to its thread by {@link CallerFilter}. */
public final class CallerContext {

    private static final ThreadLocal<Caller> CURRENT = new ThreadLocal<>();

    private CallerContext() {
    }

    /** The signed-in caller, or {@code null} at startup and in background work. */
    public static Caller get() {
        return CURRENT.get();
    }

    public static void set(Caller caller) {
        CURRENT.set(caller);
    }

    public static void clear() {
        CURRENT.remove();
    }
}
