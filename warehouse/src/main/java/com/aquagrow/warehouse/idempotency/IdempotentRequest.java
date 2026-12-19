package com.aquagrow.warehouse.idempotency;

import java.util.List;

/**
 * What identifies a request for {@link IdempotencyService}: its operation, the ids in its path and its payload.
 * Without the operation and ids, one key could stand for two requests with the same payload.
 */
public record IdempotentRequest(String operation, List<String> ids, Object body) {

    public static IdempotentRequest of(String operation, Object body, String... ids) {
        return new IdempotentRequest(operation, List.of(ids), body);
    }
}
