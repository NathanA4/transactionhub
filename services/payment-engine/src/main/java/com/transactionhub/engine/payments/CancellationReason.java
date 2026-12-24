package com.transactionhub.engine.payments;

/** Why a merchant canceled a payment. Optional when canceling. */
public enum CancellationReason {
    REQUESTED_BY_CUSTOMER,
    DUPLICATE,
    FRAUDULENT,
    ABANDONED
}
