package com.transactionhub.engine.fees;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

// sandbox fee: a percentage of what was captured plus a flat amount per currency
@Component
public class FeeSchedule {

    private final long basisPoints;
    private final Map<CurrencyCode, Long> fixed;

    public FeeSchedule(@Value("${transactionhub.fees.basis-points}") long basisPoints,
            @Value("${transactionhub.fees.fixed}") String fixed) {
        if (basisPoints < 0 || basisPoints > 10_000) {
            throw new IllegalArgumentException("basis-points must be between 0 and 10000");
        }
        this.basisPoints = basisPoints;
        this.fixed = parseFixed(fixed);
    }

    /** Never more than the captured amount, so a merchant can't go negative on a tiny payment. */
    public Money feeFor(Money captured) {
        long amount = captured.minorUnits();
        // half up, so 0.5 of a cent goes to the platform
        long percentage = (Math.multiplyExact(amount, basisPoints) + 5_000) / 10_000;
        long fee = percentage + fixed.getOrDefault(captured.currency(), 0L);
        return new Money(Math.min(fee, amount), captured.currency());
    }

    // "CAD:30,JPY:40" -> amounts in each currency's smallest unit
    private static Map<CurrencyCode, Long> parseFixed(String value) {
        Map<CurrencyCode, Long> result = new EnumMap<>(CurrencyCode.class);
        for (String pair : value.split(",")) {
            if (pair.isBlank()) {
                continue;
            }
            String[] parts = pair.trim().split(":");
            if (parts.length != 2 || Long.parseLong(parts[1].trim()) < 0) {
                throw new IllegalArgumentException("Bad fixed fee: " + pair);
            }
            result.put(CurrencyCode.parse(parts[0].trim()), Long.parseLong(parts[1].trim()));
        }
        return result;
    }
}
