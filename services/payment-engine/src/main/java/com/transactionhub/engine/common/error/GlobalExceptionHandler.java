package com.transactionhub.engine.common.error;

import com.transactionhub.engine.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/**
 * Maps every exception to the {@link ApiError} envelope. Unexpected failures are logged with the
 * request ID, and the client gets a generic message. Internal details never leave the server.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final Pattern DUPLICATE_FIELD = Pattern.compile("^Duplicate Object property \"([^\"]+)\"");

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> handleApiException(ApiException ex, HttpServletRequest request) {
        return ResponseEntity.status(ex.status())
                .body(ApiError.of(ex.type(), ex.code(), ex.getMessage(), ex.param(), RequestIdFilter.current(request)));
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiError> handleAccessDenied(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiError.of(ErrorType.PERMISSION, "permission_denied",
                        "You do not have permission to do this", null, RequestIdFilter.current(request)));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ApiError> handleConcurrentUpdate(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiError.of(ErrorType.INVALID_REQUEST, "concurrent_update",
                        "This was changed by another request. Reload it and try again.", null,
                        RequestIdFilter.current(request)));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiError.of(ErrorType.API, "internal_error",
                        "An unexpected error occurred. Retry with the same idempotency key.", null,
                        RequestIdFilter.current(request)));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        FieldError field = ex.getBindingResult().getFieldError();
        String param = field != null ? snakeCase(field.getField()) : null;
        String message = field != null ? param + " " + field.getDefaultMessage() : "Request validation failed";
        return ResponseEntity.badRequest()
                .body(ApiError.of(ErrorType.INVALID_REQUEST, "parameter_invalid", message, param, requestId(request)));
    }

    /** Names the field at fault, such as amount in {"amount": 10.5}, instead of a generic message. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex.getMostSpecificCause() instanceof UnrecognizedPropertyException unknown) {
            String param = unknown.getPropertyName();
            return invalidParameter("parameter_unknown", "Unknown parameter: " + param, param, request);
        }
        if (ex.getMostSpecificCause() instanceof StreamReadException read && read.getOriginalMessage() != null) {
            Matcher duplicate = DUPLICATE_FIELD.matcher(read.getOriginalMessage());
            if (duplicate.find()) {
                String param = duplicate.group(1);
                return invalidParameter("parameter_duplicate", "Parameter sent more than once: " + param, param, request);
            }
        }
        if (ex.getMostSpecificCause() instanceof JacksonException jackson && !jackson.getPath().isEmpty()) {
            List<JacksonException.Reference> path = jackson.getPath();
            String param = path.get(path.size() - 1).getPropertyName();
            if (param != null) {
                return invalidParameter("parameter_invalid", "Invalid value for " + param, param, request);
            }
        }
        return super.handleHttpMessageNotReadable(ex, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String param = ex instanceof MethodArgumentTypeMismatchException mismatch ? mismatch.getName()
                : ex.getPropertyName();
        if (param == null) {
            return super.handleTypeMismatch(ex, headers, status, request);
        }
        return invalidParameter("parameter_invalid", "Invalid value for " + param, param, request);
    }

    /** Covers the framework's standard MVC exceptions: 404, 405, 415, unreadable JSON, and so on. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String code = switch (status.value()) {
            case 400 -> "invalid_request";
            case 404 -> "resource_missing";
            case 405 -> "method_not_allowed";
            case 406 -> "not_acceptable";
            case 415 -> "unsupported_media_type";
            default -> "request_failed";
        };
        String message = status.value() == 400 ? "Malformed request body or parameters" : reason(status);
        ErrorType type = status.is5xxServerError() ? ErrorType.API : ErrorType.INVALID_REQUEST;
        return ResponseEntity.status(status).headers(headers)
                .body(ApiError.of(type, code, message, null, requestId(request)));
    }

    private static ResponseEntity<Object> invalidParameter(
            String code, String message, String param, WebRequest request) {
        return ResponseEntity.badRequest()
                .body(ApiError.of(ErrorType.INVALID_REQUEST, code, message, param, requestId(request)));
    }

    /** Reports parameters by their JSON name, not their Java name. */
    private static String snakeCase(String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }

    private static String reason(HttpStatusCode status) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        return resolved != null ? resolved.getReasonPhrase() : "Request failed";
    }

    private static String requestId(WebRequest request) {
        if (request instanceof NativeWebRequest nativeRequest) {
            HttpServletRequest servletRequest = nativeRequest.getNativeRequest(HttpServletRequest.class);
            if (servletRequest != null) {
                return RequestIdFilter.current(servletRequest);
            }
        }
        return null;
    }
}
