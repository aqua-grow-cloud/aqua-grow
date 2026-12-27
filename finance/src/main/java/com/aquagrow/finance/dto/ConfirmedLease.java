package com.aquagrow.finance.dto;

import java.util.List;

/** @param warnings what looks wrong but was recorded all the same */
public record ConfirmedLease(LeaseResponse lease, List<String> warnings) {
}
