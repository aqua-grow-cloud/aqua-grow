package com.aquagrow.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErrorResponse {
    private String message;
    private ErrorType type;
    private Map<String, String> fieldErrors;
    /** {@link #RETRYABLE}, or absent. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String code;

    /** Not refused: the same request, under the same Idempotency-Key, may still get through. */
    public static final String RETRYABLE = "RETRYABLE";

    public enum ErrorType {
        VALIDATION_ERROR,
        BUSINESS_ERROR,
        SYSTEM_ERROR
    }

    public static ErrorResponse validationError(String message, Map<String, String> fieldErrors) {
        return ErrorResponse.builder()
                .message(message)
                .type(ErrorType.VALIDATION_ERROR)
                .fieldErrors(fieldErrors)
                .build();
    }

    public static ErrorResponse businessError(String message) {
        return ErrorResponse.builder()
                .message(message)
                .type(ErrorType.BUSINESS_ERROR)
                .build();
    }

    public static ErrorResponse systemError(String message) {
        return ErrorResponse.builder()
                .message(message)
                .type(ErrorType.SYSTEM_ERROR)
                .build();
    }
}
