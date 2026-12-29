package com.aquagrow.api.dto;

import com.aquagrow.warehouse.contract.WarehouseApi;

import java.util.List;

/**
 * The signed-in account's standing with the feed warehouse.
 *
 * @param configured    this api uses a warehouse at all; when false every other field is empty or false
 * @param reachable     the warehouse answered just now; when false, {@code companyStatus} is the last known one and
 *                      {@code availability} and {@code accesses} are empty
 * @param companyStatus NOT_ENROLLED, REQUESTED, REJECTED, ENROLLED, ACTIVE or
 *                      SUSPENDED; null if the warehouse has never answered
 * @param enrolled      the operator has enrolled the company (ENROLLED, ACTIVE or SUSPENDED)
 * @param switchedOn    the company feeds from the warehouse (ACTIVE); a suspended company is not
 * @param availability  the kg of each feed type the company may draw; only while enrolled and not suspended
 * @param accesses      this account's requests, newest first
 * @param companyName   the company's name as the login states it, or null
 */
public record FeedAccessOverview(boolean configured, boolean reachable, String companyStatus, boolean enrolled,
                                 boolean switchedOn, List<WarehouseApi.Availability> availability,
                                 List<FeedAccessView> accesses, String companyName) {
}
