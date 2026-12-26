package com.transactionhub.engine.gateway;

/** Something other than a normal approve or decline came back from the gateway, or nothing did. */
public class GatewayException extends RuntimeException {

    public enum Kind {
        /** The gateway refused the request itself, for example an unknown test card. Retrying will not help. */
        REJECTED,
        /** No answer in time. The gateway may still have decided, so look it up before trying again. */
        TIMEOUT,
        /** The gateway could not be reached or failed. Nothing was decided. */
        UNAVAILABLE
    }

    private final Kind kind;
    private final String code;

    public GatewayException(Kind kind, String code, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.code = code;
    }

    public Kind kind() {
        return kind;
    }

    /** The gateway's own error code when it sent one, such as unknown_test_card. */
    public String code() {
        return code;
    }
}
