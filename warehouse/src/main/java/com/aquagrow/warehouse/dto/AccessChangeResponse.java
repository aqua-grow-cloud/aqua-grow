package com.aquagrow.warehouse.dto;

import com.aquagrow.warehouse.model.AccessChangeStatus;
import com.aquagrow.warehouse.model.FeedAccess;
import com.aquagrow.warehouse.model.FeedAccessChange;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A change to an access as callers see it: what the access is, or was when the change was decided, what was asked and
 * what was granted.
 *
 * @param companyName filled in for the operator
 */
public record AccessChangeResponse(String id, String accessId, String companyId, String companyName, String batchId,
                                   String batchName, List<String> pondNames, List<String> currentFeedTypes,
                                   BigDecimal currentMaxKgPerDay, LocalDate currentValidTo,
                                   List<String> askedFeedTypes, BigDecimal askedMaxKgPerDay, LocalDate askedValidTo,
                                   List<String> grantedFeedTypes, BigDecimal grantedMaxKgPerDay,
                                   LocalDate grantedValidTo, AccessChangeStatus status, Instant createdAt,
                                   Instant decidedAt) {

    public static AccessChangeResponse of(FeedAccessChange change, FeedAccess access, String companyName) {
        boolean recorded = change.getPreviousValidTo() != null;
        return new AccessChangeResponse(change.getId(), access.getId(), access.getTenantId(), companyName,
                access.getBatchId(), access.getBatchName(), List.copyOf(access.getPondNames()),
                List.copyOf(recorded ? change.getPreviousFeedTypes() : access.getFeedTypes()),
                recorded ? change.getPreviousMaxKgPerDay() : access.getMaxKgPerDay(),
                recorded ? change.getPreviousValidTo() : access.getValidTo(),
                List.copyOf(change.getAskedFeedTypes()), change.getAskedMaxKgPerDay(), change.getAskedValidTo(),
                change.getGrantedFeedTypes() == null ? null : List.copyOf(change.getGrantedFeedTypes()),
                change.getGrantedMaxKgPerDay(), change.getGrantedValidTo(), change.getStatus(),
                change.getCreatedAt(), change.getDecidedAt());
    }
}
