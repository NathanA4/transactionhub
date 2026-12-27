package com.transactionhub.engine.payments;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/**
 * Why a payment was declined, in our own words. Gateways each have their own codes, so they are mapped onto this
 * short list and anything new or unknown becomes GENERIC_DECLINE instead of leaking through.
 */
public enum DeclineCode {
    CARD_DECLINED("The card was declined. The customer can try another card.", true),
    INSUFFICIENT_FUNDS("The card does not have enough funds. The customer can try another card.", true),
    EXPIRED_CARD("The card has expired. The customer can try another card.", true),
    INVALID_PAYMENT_METHOD("The gateway did not accept this payment method. Check the test card token.", false),
    GENERIC_DECLINE("The payment was declined.", true);

    private final String message;
    private final boolean customerCanRetry;

    DeclineCode(String message, boolean customerCanRetry) {
        this.message = message;
        this.customerCanRetry = customerCanRetry;
    }

    /** Maps a gateway's decline or rejection code. Null or unknown codes are a generic decline. */
    public static DeclineCode fromGateway(String gatewayCode) {
        if (gatewayCode == null) {
            return GENERIC_DECLINE;
        }
        return switch (gatewayCode) {
            case "card_declined" -> CARD_DECLINED;
            case "insufficient_funds" -> INSUFFICIENT_FUNDS;
            case "expired_card" -> EXPIRED_CARD;
            case "unknown_test_card", "real_card_number" -> INVALID_PAYMENT_METHOD;
            default -> GENERIC_DECLINE;
        };
    }

    /** Lowercase in the API, like every other code we return. */
    @JsonValue
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String message() {
        return message;
    }

    /**
     * True when another card might work. False means the request itself was wrong, which retrying with a new
     * payment will not fix either.
     */
    public boolean customerCanRetry() {
        return customerCanRetry;
    }
}
