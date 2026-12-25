package com.transactionhub.engine.gateway;

import java.time.Instant;

/**
 * The gateway's decision on one authorization. The id doubles as the approval code shown on receipts. The card
 * token is deliberately not kept here.
 */
public record GatewayAuthorization(
        String id,
        String reference,
        long amount,
        String currency,
        Status status,
        String declineCode,
        Instant createdAt) {

    public enum Status { APPROVED, DECLINED }

    public boolean approved() {
        return status == Status.APPROVED;
    }
}
