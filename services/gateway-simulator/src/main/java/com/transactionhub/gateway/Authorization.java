package com.transactionhub.gateway;

import java.time.Instant;

/** The gateway's answer to one authorization request. */
public record Authorization(
        String id,
        String reference,
        long amount,
        String currency,
        String cardToken,
        Status status,
        String declineCode,
        Instant createdAt) {

    public enum Status { APPROVED, DECLINED }

    boolean sameRequestAs(long otherAmount, String otherCurrency, String otherCardToken) {
        return amount == otherAmount && currency.equals(otherCurrency) && cardToken.equals(otherCardToken);
    }
}
