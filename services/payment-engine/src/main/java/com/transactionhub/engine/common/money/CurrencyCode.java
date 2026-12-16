package com.transactionhub.engine.common.money;

import java.util.Locale;

/** Supported ISO 4217 currencies. Must match the {@code currencies} table, which a test verifies. */
public enum CurrencyCode {
    AUD(2),
    CAD(2),
    ETB(2),
    EUR(2),
    GBP(2),
    JPY(0),
    USD(2);

    private final int minorUnitDigits;

    CurrencyCode(int minorUnitDigits) {
        this.minorUnitDigits = minorUnitDigits;
    }

    /** Number of decimal digits in the minor unit: 2 for USD cents, 0 for JPY. */
    public int minorUnitDigits() {
        return minorUnitDigits;
    }

    /** Accepts any letter case, so API clients may send {@code usd} or {@code USD}. */
    public static CurrencyCode parse(String code) {
        try {
            return valueOf(code.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported currency: '" + code + "'", ex);
        }
    }
}
