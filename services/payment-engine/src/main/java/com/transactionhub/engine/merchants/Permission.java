package com.transactionhub.engine.merchants;

/** An action a role may be allowed to do. Endpoints check these, never role names. */
public enum Permission {
    MERCHANT_UPDATE,
    USERS_READ,
    USERS_MANAGE,
    PAYMENTS_READ,
    PAYMENTS_CREATE,
    PAYMENTS_CANCEL,
    PAYMENTS_CAPTURE,
    PAYMENTS_REFUND
}
