package com.transactionhub.engine.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Wire format for every non-2xx API response.
 *
 * <pre>{"error": {"type": "invalid_request_error", "code": "parameter_invalid", "message": "...",
 *            "param": "amount", "request_id": "req_..."}}</pre>
 */
public record ApiError(Body error) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Body(String type, String code, String message, String param, String requestId) {}

    public static ApiError of(ErrorType type, String code, String message, String param, String requestId) {
        return new ApiError(new Body(type.wireName(), code, message, param, requestId));
    }
}
