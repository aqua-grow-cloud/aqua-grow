package com.aquagrow.api.service;

import com.aquagrow.api.model.Batch;

/**
 * The status of some seeds of a batch changed. Published inside the changing transaction, after the batch is saved,
 * so that listeners act in the same transaction.
 */
public record BatchSeedsChangedEvent(Batch batch) {
}
