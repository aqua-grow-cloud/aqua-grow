package com.aquagrow.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A company asking to enrol with the feed warehouse, under this name. */
public record EnrolmentRequest(@NotBlank @Size(max = 255) String name) {
}
