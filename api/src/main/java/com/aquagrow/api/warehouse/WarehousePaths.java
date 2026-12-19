package com.aquagrow.api.warehouse;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.AntPathMatcher;

import java.util.List;
import java.util.Map;

/**
 * The api requests that call the feed warehouse. They run without an open session (open-in-view), so that no
 * database connection is held while the warehouse answers: a slow warehouse must not drain the pool for every farm.
 * <p>
 * Add a path here when an endpoint starts calling the warehouse. On these requests the tenant filter is not switched
 * on by {@code TenantAspect} (it lives on the open session), so their queries must name the tenant themselves or
 * switch the filter on in their own transaction, and their services refuse to call the warehouse with an
 * EntityManager bound to the thread (see {@link WarehouseCalls#requireNoOpenSession}).
 */
public final class WarehousePaths {

    /** Every method. */
    public static final List<String> WITHOUT_OPEN_SESSION = List.of("/api/feed-access", "/api/feed-access/**");

    /**
     * Only these methods: the feed log writes, which may draw or return feed. Reading feed logs keeps its open
     * session and its tenant filter.
     */
    public static final Map<String, List<String>> WRITES_WITHOUT_OPEN_SESSION = Map.of(
            "POST", List.of("/api/feed-logs", "/api/feed-logs/bulk"),
            "PUT", List.of("/api/feed-logs/*"),
            "DELETE", List.of("/api/feed-logs/*"));

    private static final AntPathMatcher PATHS = new AntPathMatcher();

    private WarehousePaths() {
    }

    public static boolean isWithoutOpenSession(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (WITHOUT_OPEN_SESSION.stream().anyMatch(pattern -> PATHS.match(pattern, path))) {
            return true;
        }
        return WRITES_WITHOUT_OPEN_SESSION.getOrDefault(request.getMethod(), List.of()).stream()
                .anyMatch(pattern -> PATHS.match(pattern, path));
    }
}
