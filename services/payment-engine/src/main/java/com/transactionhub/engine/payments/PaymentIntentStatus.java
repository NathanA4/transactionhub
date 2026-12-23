package com.transactionhub.engine.payments;

import java.util.EnumSet;
import java.util.Set;

/**
 * Where a payment is in its life, and where it may go next. This is the only place the allowed moves are
 * written down, so a payment can never jump from created straight to succeeded or come back from canceled.
 */
public enum PaymentIntentStatus {
    /** Created, nothing sent to a gateway yet. */
    REQUIRES_CONFIRMATION,
    /** Sent to a gateway, outcome not known yet. A timeout leaves the payment here until we find out. */
    PROCESSING,
    /** Approved and held, waiting for the merchant to collect it. */
    REQUIRES_CAPTURE,
    SUCCEEDED,
    /** Final. Trying again means creating a new payment. */
    DECLINED,
    CANCELED,
    EXPIRED;

    public Set<PaymentIntentStatus> allowedNext() {
        return switch (this) {
            case REQUIRES_CONFIRMATION -> EnumSet.of(PROCESSING, CANCELED, EXPIRED);
            case PROCESSING -> EnumSet.of(REQUIRES_CAPTURE, SUCCEEDED, DECLINED);
            case REQUIRES_CAPTURE -> EnumSet.of(SUCCEEDED, CANCELED, EXPIRED);
            case SUCCEEDED, DECLINED, CANCELED, EXPIRED -> EnumSet.noneOf(PaymentIntentStatus.class);
        };
    }

    public boolean canMoveTo(PaymentIntentStatus next) {
        return allowedNext().contains(next);
    }

    public boolean isFinal() {
        return allowedNext().isEmpty();
    }
}
