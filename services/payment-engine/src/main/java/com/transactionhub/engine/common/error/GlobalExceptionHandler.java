package com.transactionhub.engine.common.error;

import com.transactionhub.engine.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps every exception to the {@link ApiError} envelope. Unexpected failures are logged with the
 * request ID, and the client gets a generic message. Internal details never leave the server.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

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
        String param = field != null ? field.getField() : null;
        String message = field != null ? param + " " + field.getDefaultMessage() : "Request validation failed";
        return ResponseEntity.badRequest()
                .body(ApiError.of(ErrorType.INVALID_REQUEST, "parameter_invalid", message, param, requestId(request)));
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
