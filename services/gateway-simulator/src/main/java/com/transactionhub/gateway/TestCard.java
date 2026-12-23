package com.transactionhub.gateway;

import java.util.Arrays;
import java.util.Optional;

/** The made-up cards the simulator understands. Each one always gives the same result. */
public enum TestCard {
    VISA("tok_visa", null, Speed.NORMAL),
    MASTERCARD("tok_mastercard", null, Speed.NORMAL),
    DECLINED("tok_declined", "card_declined", Speed.NORMAL),
    INSUFFICIENT_FUNDS("tok_insufficient_funds", "insufficient_funds", Speed.NORMAL),
    EXPIRED("tok_expired_card", "expired_card", Speed.NORMAL),
    /** Approved, but slowly. */
    SLOW("tok_slow", null, Speed.SLOW),
    /** Approved, but the answer arrives after the caller has given up waiting. */
    TIMEOUT("tok_timeout", null, Speed.TIMEOUT);

    enum Speed { NORMAL, SLOW, TIMEOUT }

    private final String token;
    private final String declineCode;
    private final Speed speed;

    TestCard(String token, String declineCode, Speed speed) {
        this.token = token;
        this.declineCode = declineCode;
        this.speed = speed;
    }

    public static Optional<TestCard> fromToken(String token) {
        return Arrays.stream(values()).filter(card -> card.token.equals(token)).findFirst();
    }

    public String token() {
        return token;
    }

    public boolean approves() {
        return declineCode == null;
    }

    public String declineCode() {
        return declineCode;
    }

    Speed speed() {
        return speed;
    }
}
