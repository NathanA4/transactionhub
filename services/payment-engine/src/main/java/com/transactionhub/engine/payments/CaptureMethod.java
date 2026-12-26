package com.transactionhub.engine.payments;

/** When the money is collected after the gateway approves a payment. */
public enum CaptureMethod {
    /** Collected straight away. The payment ends as SUCCEEDED. */
    AUTOMATIC,
    /** Held until the merchant captures it, for example when an order ships. The payment waits in REQUIRES_CAPTURE. */
    MANUAL
}
