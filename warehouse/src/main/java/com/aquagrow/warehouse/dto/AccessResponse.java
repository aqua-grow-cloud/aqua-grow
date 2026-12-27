package com.aquagrow.warehouse.dto;

import com.aquagrow.warehouse.model.AccessStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A batch's access as callers see it, made by {@code AccessService}. It never carries the token or its hash.
 *
 * The last four are objects, not primitives: answers stored for repeated requests before they existed lack them.
 *
 * @param expired        approved, but past its last valid date
 * @param tokenIssued    a token has been collected
 * @param companyName    filled in for the operator
 * @param lateEntryUntil the last day on which feeding from within the dates can be entered; null before approval
 * @param drawable       feeding can be entered now, late entry included
 * @param changeable     the farm can ask to extend or widen it
 * @param latestChange   the last change asked for, or null
 */
public record AccessResponse(String id, String companyId, String companyName, String accountId, String batchId,
                             String batchName, List<String> pondNames, List<String> requestedFeedTypes,
                             BigDecimal expectedKgPerDay, LocalDate requestedFrom, LocalDate requestedTo,
                             List<String> feedTypes, BigDecimal maxKgPerDay, LocalDate validFrom,
                             LocalDate validTo, AccessStatus status, boolean expired, boolean tokenIssued,
                             Instant createdAt, Instant decidedAt, LocalDate lateEntryUntil, Boolean drawable,
                             Boolean changeable, AccessChangeResponse latestChange) {
}
