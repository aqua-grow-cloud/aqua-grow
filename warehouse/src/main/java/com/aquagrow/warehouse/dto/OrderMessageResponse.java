package com.aquagrow.warehouse.dto;

/** The link and number are null when the supplier has no phone number. */
public record OrderMessageResponse(String message, String whatsappLink, String phoneNumber) {
}
