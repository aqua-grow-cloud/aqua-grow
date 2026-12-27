package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.LeaseStatus;
import com.aquagrow.finance.service.LeaseService.PondRef;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * @param end         the last day, earlier than first agreed if the lease was ended early
 * @param endReason   why it was ended early, if it was
 * @param endedBy     who ended it early, if anyone did
 * @param total       what the instalments that were not cancelled add up to
 * @param due         the part of the total not settled yet, whenever it falls due
 * @param instalments in the order they fall due
 */
public record LeaseResponse(String id, String owner, List<PondRef> ponds, BigDecimal acres, BigDecimal ratePerAcre,
                            LocalDate start, LocalDate end, String endReason, String endedBy, LeaseStatus status,
                            BigDecimal total, BigDecimal settled, BigDecimal due, List<InstalmentResponse> instalments,
                            Instant createdAt, String createdBy) {
}
