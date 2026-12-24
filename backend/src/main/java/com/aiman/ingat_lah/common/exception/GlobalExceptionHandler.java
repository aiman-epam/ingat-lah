package com.aiman.ingat_lah.common.exception;

import com.aiman.ingat_lah.common.ResponseUtil;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.MismatchedInputException;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The only place where exceptions become HTTP responses. Every body is a {@link ResponseUtil}.
 * <p>
 * Extends {@link ResponseEntityExceptionHandler} so Spring MVC's own exceptions (malformed JSON,
 * unknown URL, wrong method, type mismatch, ...) keep their correct status codes instead of falling
 * through to the generic 500 handler.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String VALIDATION_FAILED_MSG = "Validation failed";
    private static final String INTERNAL_ERROR_MSG = "An unexpected error occurred";
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ResponseUtil> handleNotFound(ResourceNotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ResponseUtil> handleUnauthorized(UnauthorizedException ex) {
        return error(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ResponseUtil> handleForbidden(ForbiddenException ex) {
        return error(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ResponseUtil> handleConflict(ConflictException ex) {
        return error(HttpStatus.CONFLICT, ex.getMessage());
    }

    /**
     * The wait is rounded up to whole seconds, and is at least 1, so a client never retries too early. Not logged here:
     * the limiter logs the first block of each key in each window, and a log line per request would be a flood.
     */
    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<ResponseUtil> handleTooManyRequests(TooManyRequestsException ex) {
        long seconds = Math.max(1, (ex.getRetryAfter().toMillis() + 999) / 1000);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                .body(ResponseUtil.createErrorResponse(ex.getMessage()));
    }

    /** Two writes to one row from the same version: the later one lost the race. */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ResponseUtil> handleOptimisticLock() {
        return error(HttpStatus.CONFLICT, "It was changed at the same time. Reload it and try again");
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ResponseUtil> handleBadRequest(BadRequestException ex) {
        return error(
                HttpStatus.BAD_REQUEST,
                ex.getMessage()
        );
    }

    /** Thrown inside controllers/services (e.g. wrong password at login). Filter-chain 401s go through the entry point. */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ResponseUtil> handleAuthentication(AuthenticationException ex) {
        String message = ex instanceof BadCredentialsException ? "Invalid email or password" : "Authentication failed";
        return error(HttpStatus.UNAUTHORIZED, message);
    }

    /** Thrown inside controllers/services (e.g. method security). Filter-chain 403s go through the access denied handler. */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ResponseUtil> handleAccessDenied(AccessDeniedException ex) {
        return error(HttpStatus.FORBIDDEN, "Access denied");
    }

    /**
     * Only a unique-key violation is a client conflict (409), e.g. two requests racing to register the same email.
     * Any other integrity error (NOT NULL, CHECK, foreign key) means validation missed something: that is a server
     * bug, so it is a 500. The unique-violation log line carries the constraint name, never the database message,
     * because that message contains the conflicting value (e.g. an email address).
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ResponseUtil> handleDataIntegrity(DataIntegrityViolationException ex) {
        String sqlState = sqlStateOf(ex);
        if (UNIQUE_VIOLATION_SQL_STATE.equals(sqlState)) {
            log.warn("Unique constraint violated: {}", constraintNameOf(ex));
            return error(HttpStatus.CONFLICT, "Request conflicts with existing data");
        }
        log.error("Data integrity violation (SQLState {}, constraint {})", sqlState, constraintNameOf(ex), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ResponseUtil.createErrorResponse(INTERNAL_ERROR_MSG));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ResponseUtil> handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ResponseUtil.createErrorResponse(INTERNAL_ERROR_MSG));
    }

    /** {@code @Valid @RequestBody} failures: field name to message, returned in {@code data}. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request
    ) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        for (ObjectError globalError : ex.getBindingResult().getGlobalErrors()) {
            errors.putIfAbsent(globalError.getObjectName(), globalError.getDefaultMessage());
        }
        log.warn("Validation failed: {}", errors);
        return ResponseEntity.status(status)
                .headers(headers)
                .body(ResponseUtil.createErrorResponse(VALIDATION_FAILED_MSG, errors));
    }

    /**
     * A body value of the wrong type (e.g. {@code "priority": "URGENT"}) becomes a field error in {@code data},
     * like a validation failure. Malformed JSON stays a plain 400.
     */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request
    ) {
        if (ex.getCause() instanceof MismatchedInputException mismatch && !mismatch.getPath().isEmpty()) {
            String field = mismatch.getPath().stream()
                    .map(JacksonException.Reference::getPropertyName)
                    .filter(Objects::nonNull)
                    .collect(Collectors.joining("."));
            if (field.isBlank()) {
                field = "body";   // the path had only array positions, so there is no property name to report
            }
            Map<String, String> errors = Map.of(field, invalidValueMessage(mismatch.getTargetType()));
            log.warn("Validation failed: {}", errors);
            return ResponseEntity.status(status)
                    .headers(headers)
                    .body(ResponseUtil.createErrorResponse(VALIDATION_FAILED_MSG, errors));
        }
        return super.handleHttpMessageNotReadable(ex, headers, status, request);
    }

    /**
     * A query parameter or path variable of the wrong type (e.g. {@code ?status=WRONG}, or an id that is not a UUID)
     * becomes a field error in {@code data}, like a body error. Spring's default message names Java classes.
     */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            @NonNull TypeMismatchException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request
    ) {
        String field = ex instanceof MethodArgumentTypeMismatchException mismatch
                ? mismatch.getName()
                : ex.getPropertyName();
        Map<String, String> errors = Map.of(
                field == null ? "parameter" : field, invalidValueMessage(ex.getRequiredType()));
        log.warn("Validation failed: {}", errors);
        return ResponseEntity.status(status)
                .headers(headers)
                .body(ResponseUtil.createErrorResponse(VALIDATION_FAILED_MSG, errors));
    }

    /** Validation failures on {@code @RequestParam}/{@code @PathVariable} constraints. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request
    ) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getParameterValidationResults().forEach(result -> {
            if (result instanceof ParameterErrors parameterErrors) {
                // A validated object: one entry per field, like MethodArgumentNotValidException.
                parameterErrors.getFieldErrors()
                        .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
                parameterErrors.getGlobalErrors()
                        .forEach(error -> errors.putIfAbsent(error.getObjectName(), error.getDefaultMessage()));
            } else {
                String name = result.getMethodParameter().getParameterName();
                String key = name == null ? "parameter" : name;
                result.getResolvableErrors().forEach(error -> errors.putIfAbsent(key, error.getDefaultMessage()));
            }
        });
        log.warn("Validation failed: {}", errors);
        return ResponseEntity.status(status)
                .headers(headers)
                .body(ResponseUtil.createErrorResponse(VALIDATION_FAILED_MSG, errors));
    }

    /** Every other Spring MVC exception: keep Spring's status, swap the ProblemDetail body for ResponseUtil. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            @NonNull Exception ex,
            Object body,
            @NonNull HttpHeaders headers,
            HttpStatusCode statusCode,
            @NonNull WebRequest request
    ) {
        String message;
        if (statusCode.is5xxServerError()) {
            log.error("Spring MVC error", ex);
            message = INTERNAL_ERROR_MSG;
        } else {
            log.warn(
                    "Request rejected ({}): {}",
                    statusCode.value(),
                    ex.getMessage()
            );
            message = detailOf(ex, body);
        }
        return ResponseEntity.status(statusCode)
                .headers(headers)
                .body(ResponseUtil.createErrorResponse(message));
    }

    /** Spring's own 4xx messages are safe to show (e.g. "No static resource api/foo."). */
    private static String detailOf(Exception ex, Object body) {
        ProblemDetail problem = body instanceof ProblemDetail pd ? pd
                : ex instanceof ErrorResponse errorResponse ? errorResponse.getBody()
                : null;
        return problem != null && problem.getDetail() != null ? problem.getDetail() : ResponseUtil.FAILED_MSG;
    }

    private static String invalidValueMessage(Class<?> targetType) {
        if (targetType != null && targetType.isEnum()) {
            return "must be one of " + Arrays.toString(targetType.getEnumConstants());
        }
        if (LocalDate.class.equals(targetType)) {
            return "must be a date like 2026-12-31";
        }
        return "has an invalid value";
    }

    private static String sqlStateOf(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof SQLException sqlException && sqlException.getSQLState() != null) {
                return sqlException.getSQLState();
            }
        }
        return null;
    }

    private static String constraintNameOf(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                return violation.getConstraintName();
            }
        }
        return "unknown";
    }

    private ResponseEntity<ResponseUtil> error(HttpStatus status, String message) {
        log.warn("Request rejected ({}): {}", status.value(), message);
        return ResponseEntity.status(status).body(ResponseUtil.createErrorResponse(message));
    }
}
