package com.aquagrow.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Result of a bulk feed log: created ids, total kg deducted and stock left. Stock left is absent when the feed
 * warehouse could not say what the company may still draw.
 */
public record BulkFeedLogResponse(List<String> createdIds, double totalKg,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) Double remainingStockKg) {
}
