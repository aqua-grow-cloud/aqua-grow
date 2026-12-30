package com.aquagrow.finance.exception;

import com.aquagrow.finance.dto.ErrorResponse;
import com.aquagrow.finance.idempotency.IdempotencyConflictException;
import com.aquagrow.finance.security.TenantIsolationException;
import jakarta.persistence.OptimisticLockException;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.HashMap;
import java.util.Map;

@ControllerAdvice
@Slf4j
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String UNEXPECTED_ERROR = "An unexpected error occurred. Please try again later.";

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        Map<String, String> fieldErrors = new HashMap<>();
        ex.getBindingResult().getAllErrors().forEach((error) -> {
            String fieldName = ((FieldError) error).getField();
            String errorMessage = error.getDefaultMessage();
            fieldErrors.put(fieldName, errorMessage);
        });

        ErrorResponse errorResponse = ErrorResponse.validationError(
                "Validation failed. Please check the highlighted fields.",
                fieldErrors);

        return new ResponseEntity<>(errorResponse, headers, HttpStatus.BAD_REQUEST);
    }

    /**
     * Every other error the framework raises (missing header, unreadable body, unknown path,
     * ResponseStatusException, ...): keeps its status and headers, in this API's error shape.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        TenantIsolationException isolation = findCause(ex, TenantIsolationException.class);
        if (isolation != null) {
            ResponseEntity<ErrorResponse> refused = handleTenantIsolation(isolation, request);
            return new ResponseEntity<>(refused.getBody(), refused.getStatusCode());
        }

        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, status, request);
        if (response == null) {
            return null;
        }
        if (response.getStatusCode().is5xxServerError()) {
            log.error(ex.getMessage(), ex);
            return new ResponseEntity<>(ErrorResponse.systemError(UNEXPECTED_ERROR), response.getHeaders(),
                    response.getStatusCode());
        }
        String message = response.getBody() instanceof ProblemDetail problem && problem.getDetail() != null
                ? problem.getDetail()
                : "The request could not be processed.";
        return new ResponseEntity<>(ErrorResponse.businessError(message), response.getHeaders(),
                response.getStatusCode());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
        return new ResponseEntity<>(ErrorResponse.businessError("This action is not allowed"), HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusinessException(
            BusinessException ex, WebRequest request) {

        ErrorResponse errorResponse = ErrorResponse.businessError(ex.getMessage());
        return new ResponseEntity<>(errorResponse, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(NotFoundException ex, WebRequest request) {
        return new ResponseEntity<>(ErrorResponse.businessError(ex.getMessage()), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(NotAllowedException.class)
    public ResponseEntity<ErrorResponse> handleNotAllowed(NotAllowedException ex, WebRequest request) {
        return new ResponseEntity<>(ErrorResponse.businessError(ex.getMessage()), HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(FarmUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleFarmUnavailable(FarmUnavailableException ex, WebRequest request) {
        return new ResponseEntity<>(ErrorResponse.systemError(ex.getMessage()), HttpStatus.SERVICE_UNAVAILABLE);
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ErrorResponse> handleIdempotencyConflict(
            IdempotencyConflictException ex, WebRequest request) {
        return new ResponseEntity<>(ErrorResponse.businessError(ex.getMessage()), HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgumentException(
            IllegalArgumentException ex, WebRequest request) {

        ErrorResponse errorResponse = ErrorResponse.businessError(ex.getMessage());
        return new ResponseEntity<>(errorResponse, HttpStatus.BAD_REQUEST);
    }

    /**
     * Another change got there first: a duplicate row or a stale version. The Hibernate and JPA types are what a
     * flush by hand throws, which Spring does not translate.
     */
    @ExceptionHandler({DataIntegrityViolationException.class, ConstraintViolationException.class,
            OptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<ErrorResponse> handleConflict(Exception ex, WebRequest request) {
        log.warn("Conflicting change refused", ex);
        return new ResponseEntity<>(ErrorResponse.businessError(
                "This clashes with another change. Refresh and try again."), HttpStatus.CONFLICT);
    }

    @ExceptionHandler(TenantIsolationException.class)
    public ResponseEntity<ErrorResponse> handleTenantIsolation(
            TenantIsolationException ex, WebRequest request) {
        HttpStatus status = ex.getKind() == TenantIsolationException.Kind.NOT_FOUND
                ? HttpStatus.NOT_FOUND : HttpStatus.FORBIDDEN;
        return new ResponseEntity<>(ErrorResponse.businessError(ex.getMessage()), status);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGlobalException(
            Exception ex, WebRequest request) {

        // Hibernate and Spring wrap exceptions raised inside entity callbacks (for example while committing),
        // so look through the causes before treating this as an unexpected error.
        TenantIsolationException isolation = findCause(ex, TenantIsolationException.class);
        if (isolation != null) {
            return handleTenantIsolation(isolation, request);
        }

        ErrorResponse errorResponse = ErrorResponse.systemError(UNEXPECTED_ERROR);

        log.error(errorResponse.getMessage(), ex);

        return new ResponseEntity<>(errorResponse, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private static <T extends Throwable> T findCause(Throwable error, Class<T> type) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 15; depth++) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        return null;
    }
}
