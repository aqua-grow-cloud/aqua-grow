package com.aquagrow.api.warehouse;

import java.util.List;

/**
 * The api paths that call the feed warehouse. They run without an open session (open-in-view), so that no database
 * connection is held while the warehouse answers: a slow warehouse must not drain the pool for every farm.
 * <p>
 * Add a path here when an endpoint starts calling the warehouse. On these paths the tenant filter is not switched on
 * (it lives on the open session), so their queries must name the tenant themselves, and their services refuse to
 * call the warehouse with an EntityManager bound to the thread (see {@link WarehouseCalls#requireNoOpenSession}).
 */
public final class WarehousePaths {

    public static final List<String> WITHOUT_OPEN_SESSION = List.of("/api/feed-access", "/api/feed-access/**");

    private WarehousePaths() {
    }
}
