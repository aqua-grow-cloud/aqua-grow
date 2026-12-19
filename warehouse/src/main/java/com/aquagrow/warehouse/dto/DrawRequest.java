package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Feed for one batch and feed type: one line per feeding, all issued or none.
 *
 * @param replacesIssueIds issues of the same access to return in full first, when a feed log is edited to another
 *                         date or feed type or to more feed
 */
public record DrawRequest(String accessId, String feedType, List<Line> lines, List<String> replacesIssueIds) {

    public record Line(LocalDate feedingDate, BigDecimal kg) {
    }
}
