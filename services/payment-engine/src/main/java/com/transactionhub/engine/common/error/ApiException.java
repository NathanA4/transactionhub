package com.transactionhub.engine.common.error;

import org.springframework.http.HttpStatus;

/** A failure whose status, type, code, and message are safe to return to the API client. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final ErrorType type;
    private final String code;
    private final String param;

    public ApiException(HttpStatus status, ErrorType type, String code, String message, String param) {
        super(message);
        this.status = status;
        this.type = type;
        this.code = code;
        this.param = param;
    }

    public static ApiException notFound(String resource, String id) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorType.INVALID_REQUEST, "resource_missing",
                "No such " + resource + ": '" + id + "'", "id");
    }

    public static ApiException invalid(String code, String message, String param) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorType.INVALID_REQUEST, code, message, param);
    }

    public HttpStatus status() {
        return status;
    }

    public ErrorType type() {
        return type;
    }

    public String code() {
        return code;
    }

    public String param() {
        return param;
    }
}
