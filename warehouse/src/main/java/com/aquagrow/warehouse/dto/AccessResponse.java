package com.aquagrow.warehouse.dto;

import com.aquagrow.warehouse.model.AccessStatus;
import com.aquagrow.warehouse.model.FeedAccess;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A batch's access as callers see it. It never carries the token or its hash.
 *
 * @param expired     approved, but past its last valid date
 * @param tokenIssued a token has been collected
 * @param companyName filled in for the operator
 */
public record AccessResponse(String id, String companyId, String companyName, String accountId, String batchId,
                             String batchName, List<String> pondNames, List<String> requestedFeedTypes,
                             BigDecimal expectedKgPerDay, LocalDate requestedFrom, LocalDate requestedTo,
                             List<String> feedTypes, BigDecimal maxKgPerDay, LocalDate validFrom,
                             LocalDate validTo, AccessStatus status, boolean expired, boolean tokenIssued,
                             Instant createdAt, Instant decidedAt) {

    public static AccessResponse of(FeedAccess access, LocalDate today) {
        return of(access, today, null);
    }

    public static AccessResponse of(FeedAccess access, LocalDate today, String companyName) {
        return new AccessResponse(access.getId(), access.getTenantId(), companyName, access.getAccountId(),
                access.getBatchId(), access.getBatchName(), List.copyOf(access.getPondNames()),
                List.copyOf(access.getRequestedFeedTypes()), access.getExpectedKgPerDay(),
                access.getRequestedFrom(), access.getRequestedTo(), List.copyOf(access.getFeedTypes()),
                access.getMaxKgPerDay(), access.getValidFrom(), access.getValidTo(), access.getStatus(),
                access.isExpiredOn(today), access.getTokenIssuedAt() != null, access.getCreatedAt(),
                access.getDecidedAt());
    }
}
