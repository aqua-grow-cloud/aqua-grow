package com.aquagrow.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A company asking to enrol. Which company comes from the login, never from the request. */
public record EnrolmentRequest(@NotBlank @Size(max = 255) String name) {
}
