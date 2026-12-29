package com.aquagrow.api.dto;

import com.aquagrow.warehouse.contract.WarehouseApi;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A batch's request for warehouse feed, as the farm sees it. It never carries the feed token.
 *
 * @param status    PENDING, APPROVED, REJECTED, REVOKED or CLOSED, as the warehouse reports it
 * @param expired   approved, but past its last valid date
 * @param tokenHeld the api holds a token for it, so feeding can draw on it
 * @param closing   every seed of the batch is finished; the api is closing the access at the warehouse
 * @param lateEntryUntil the last day on which feeding from within the dates can be entered; null before approval
 * @param drawable  feeding can be entered now, late entry included
 * @param changeable the farm can ask to extend or widen it
 * @param latestChange the last change asked for, or null
 */
public record FeedAccessView(String id, String batchId, String batchName, List<String> pondNames,
                             List<String> requestedFeedTypes, BigDecimal expectedKgPerDay, LocalDate requestedFrom,
                             LocalDate requestedTo, List<String> feedTypes, BigDecimal maxKgPerDay,
                             LocalDate validFrom, LocalDate validTo, String status, boolean expired,
                             boolean tokenHeld, boolean closing, Instant createdAt, Instant decidedAt,
                             LocalDate lateEntryUntil, Boolean drawable, Boolean changeable,
                             WarehouseApi.AccessChange latestChange) {
}
