package com.transactionhub.gateway;

import org.springframework.http.HttpStatus;

class SimulatorException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    SimulatorException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    HttpStatus status() {
        return status;
    }

    String code() {
        return code;
    }
}
