package com.transactionhub.engine.payments;

/** Where a payment is in its life. */
public enum PaymentIntentStatus {
    /** Created, nothing sent to a gateway yet. */
    REQUIRES_CONFIRMATION,
    /** Sent to a gateway, outcome not known yet. */
    PROCESSING,
    /** Approved and held, waiting for the merchant to collect it. */
    REQUIRES_CAPTURE,
    SUCCEEDED,
    DECLINED,
    CANCELED,
    EXPIRED
}
