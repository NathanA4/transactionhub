package com.transactionhub.engine.common.money;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * An exact amount in one currency, held as integer minor units (2550 is 25.50 CAD, or 2550 JPY).
 *
 * <p>Arithmetic never rounds and never silently overflows: overflow throws {@link ArithmeticException},
 * and combining two currencies throws {@link IllegalArgumentException}. Amounts may be negative.
 */
public record Money(long minorUnits, CurrencyCode currency) {

    public Money {
        Objects.requireNonNull(currency, "currency");
    }

    public static Money zero(CurrencyCode currency) {
        return new Money(0, currency);
    }

    /** Rejects amounts finer than the currency allows, such as 1.005 USD, instead of rounding them. */
    public static Money ofDecimal(BigDecimal amount, CurrencyCode currency) {
        return new Money(amount.movePointRight(currency.minorUnitDigits()).longValueExact(), currency);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.addExact(minorUnits, other.minorUnits), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.subtractExact(minorUnits, other.minorUnits), currency);
    }

    public Money negated() {
        return new Money(Math.negateExact(minorUnits), currency);
    }

    public boolean isGreaterThan(Money other) {
        requireSameCurrency(other);
        return minorUnits > other.minorUnits;
    }

    public boolean isPositive() {
        return minorUnits > 0;
    }

    public boolean isZero() {
        return minorUnits == 0;
    }

    public boolean isNegative() {
        return minorUnits < 0;
    }

    public BigDecimal toDecimal() {
        return BigDecimal.valueOf(minorUnits, currency.minorUnitDigits());
    }

    @Override
    public String toString() {
        return toDecimal().toPlainString() + " " + currency;
    }

    private void requireSameCurrency(Money other) {
        if (currency != other.currency) {
            throw new IllegalArgumentException("Currency mismatch: " + currency + " and " + other.currency);
        }
    }
}
