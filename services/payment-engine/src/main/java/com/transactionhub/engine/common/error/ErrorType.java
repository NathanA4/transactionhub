package com.transactionhub.engine.common.error;

/** Coarse error categories. Clients branch on {@code type}, and on {@code code} for detail. */
public enum ErrorType {
    INVALID_REQUEST("invalid_request_error"),
    AUTHENTICATION("authentication_error"),
    PERMISSION("permission_error"),
    IDEMPOTENCY("idempotency_error"),
    RATE_LIMIT("rate_limit_error"),
    PAYMENT("payment_error"),
    API("api_error");

    private final String wireName;

    ErrorType(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }
}
