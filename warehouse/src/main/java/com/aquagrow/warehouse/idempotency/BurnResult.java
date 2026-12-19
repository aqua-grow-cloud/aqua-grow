package com.aquagrow.warehouse.idempotency;

import java.util.Optional;

/**
 * What {@link IdempotencyService#burn} found.
 *
 * @param burnedNow true only for the one call that cancelled the key; a repeated or concurrent burn gets false, so
 *                  that only one caller undoes the request's effect
 * @param response  the response of the request that used the key, if one did
 */
public record BurnResult<T>(boolean burnedNow, Optional<T> response) {
}
