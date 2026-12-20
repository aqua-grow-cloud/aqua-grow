package com.aquagrow.mcp.client;

import java.util.List;

/** Mirrors aqua-grow-api's bulk feed log response. Stock left is absent when the feed warehouse could not say. */
public record BulkFeedLogResponse(List<String> createdIds, double totalKg, Double remainingStockKg) {
}
