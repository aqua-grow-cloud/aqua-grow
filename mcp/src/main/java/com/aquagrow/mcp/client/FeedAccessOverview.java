package com.aquagrow.mcp.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * The part of aqua-grow-api's GET /api/feed-access that feeding needs.
 *
 * @param switchedOn   the company feeds from the feed warehouse, not from its own stock
 * @param reachable    the warehouse answered; when false the lists are empty
 * @param availability the kg of each feed type the company may draw
 * @param accesses     the account's requests for feed
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FeedAccessOverview(boolean switchedOn, boolean reachable, List<Availability> availability,
                                 List<Access> accesses) {

    /** A company that feeds from its own stock. */
    public static final FeedAccessOverview OFF = new FeedAccessOverview(false, false, List.of(), List.of());

    public FeedAccessOverview {
        availability = availability == null ? List.of() : availability;
        accesses = accesses == null ? List.of() : accesses;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Availability(String feedType, double availableKg) {
    }

    /**
     * One batch's request. {@code feedTypes} are the approved ones, absent until approval. {@code drawable} counts
     * the days for late entry after the end; an api that does not know it yet leaves it out.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Access(String batchId, List<String> feedTypes, String status, boolean expired, boolean closing,
                         Boolean drawable) {

        public boolean canFeed() {
            return "APPROVED".equals(status) && !closing && (drawable == null ? !expired : drawable);
        }
    }
}
