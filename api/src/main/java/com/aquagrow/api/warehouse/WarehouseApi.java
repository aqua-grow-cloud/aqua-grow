package com.aquagrow.api.warehouse;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/** The warehouse's requests and answers, as {@code warehouse/} defines them in its {@code dto} package. */
public final class WarehouseApi {

    private WarehouseApi() {
    }

    /** {@code GET /api/me}: the company's status, or NOT_ENROLLED. */
    public record Me(String status) {
    }

    /** {@code POST /api/enrolment}: the company asks to enrol under this name. */
    public record EnrolmentRequest(String name) {
    }

    /** What the company may draw of one feed type. */
    public record Availability(String feedType, BigDecimal availableKg) {
    }

    /** A batch asks for daily feed. */
    public record AccessRequest(String batchId, String batchName, List<String> pondNames, List<String> feedTypes,
                                BigDecimal expectedKgPerDay, LocalDate validFrom, LocalDate validTo) {
    }

    /** A batch's access as the warehouse shows it. It never carries the token. */
    public record Access(String id, String companyId, String companyName, String accountId, String batchId,
                         String batchName, List<String> pondNames, List<String> requestedFeedTypes,
                         BigDecimal expectedKgPerDay, LocalDate requestedFrom, LocalDate requestedTo,
                         List<String> feedTypes, BigDecimal maxKgPerDay, LocalDate validFrom, LocalDate validTo,
                         String status, boolean expired, boolean tokenIssued, Instant createdAt,
                         Instant decidedAt) {
    }

    /** Sent once by the warehouse. Never logged. */
    public record TokenResponse(String token) {

        @Override
        public String toString() {
            return "TokenResponse[token=***]";
        }
    }

    /**
     * Feed for one batch and feed type: one line per feeding, all issued or none.
     *
     * @param replacesIssueIds issues of the same access to return in full first
     */
    public record DrawRequest(String accessId, String feedType, List<Line> lines, List<String> replacesIssueIds) {

        public record Line(LocalDate feedingDate, BigDecimal kg) {
        }
    }

    public record DrawResult(List<Issued> issues) {

        public record Issued(String issueId, LocalDate feedingDate, BigDecimal kg, BigDecimal pricePerKg) {
        }
    }

    public record ReturnRequest(BigDecimal kg) {
    }

    /**
     * @param kg          returned now
     * @param remainingKg what of the issue can still be returned
     */
    public record ReturnResult(String issueId, BigDecimal kg, BigDecimal remainingKg) {
    }

    public record UsageRow(String companyId, String companyName, String batchId, String batchName, YearMonth month,
                           String feedType, BigDecimal netKg) {
    }

    public record CancelDrawRequest(String companyId, String key) {
    }

    public record SystemReturnRequest(String companyId, BigDecimal kg) {
    }

    public record SystemCloseRequest(String companyId) {
    }
}
