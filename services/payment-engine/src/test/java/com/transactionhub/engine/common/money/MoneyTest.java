package com.transactionhub.engine.common.money;

import static com.transactionhub.engine.common.money.CurrencyCode.CAD;
import static com.transactionhub.engine.common.money.CurrencyCode.ETB;
import static com.transactionhub.engine.common.money.CurrencyCode.JPY;
import static com.transactionhub.engine.common.money.CurrencyCode.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void convertsDecimalsUsingEachCurrencysMinorUnit() {
        assertThat(decimal("25.50", ETB).minorUnits()).isEqualTo(2550);
        assertThat(decimal("2550", JPY).minorUnits()).isEqualTo(2550);
        assertThat(new Money(2550, ETB).toDecimal()).isEqualTo(new BigDecimal("25.50"));
        assertThat(new Money(2550, JPY).toDecimal()).isEqualTo(new BigDecimal("2550"));
    }

    @Test
    void refusesToRoundAmountsFinerThanTheMinorUnit() {
        assertThatThrownBy(() -> decimal("1.005", USD)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> decimal("10.5", JPY)).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void addsExactlyWhereFloatingPointWouldNot() {
        assertThat(0.1 + 0.2).isNotEqualTo(0.3);
        assertThat(decimal("0.10", CAD).plus(decimal("0.20", CAD))).isEqualTo(decimal("0.30", CAD));
    }

    @Test
    void subtractsAndNegates() {
        Money result = new Money(500, CAD).minus(new Money(700, CAD));

        assertThat(result).isEqualTo(new Money(-200, CAD));
        assertThat(result.isNegative()).isTrue();
        assertThat(result.negated().isPositive()).isTrue();
        assertThat(result.plus(result.negated())).isEqualTo(Money.zero(CAD));
        assertThat(Money.zero(CAD).isZero()).isTrue();
    }

    @Test
    void comparesAmounts() {
        assertThat(new Money(2, CAD).isGreaterThan(new Money(1, CAD))).isTrue();
        assertThat(new Money(1, CAD).isGreaterThan(new Money(1, CAD))).isFalse();
    }

    @Test
    void refusesToMixCurrencies() {
        Money cad = new Money(100, CAD);
        Money usd = new Money(100, USD);

        assertThat(cad).isNotEqualTo(usd);
        assertThatIllegalArgumentException().isThrownBy(() -> cad.plus(usd));
        assertThatIllegalArgumentException().isThrownBy(() -> cad.minus(usd));
        assertThatIllegalArgumentException().isThrownBy(() -> cad.isGreaterThan(usd));
    }

    @Test
    void failsOnOverflowInsteadOfWrapping() {
        Money one = new Money(1, CAD);

        assertThatThrownBy(() -> new Money(Long.MAX_VALUE, CAD).plus(one)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> new Money(Long.MIN_VALUE, CAD).minus(one)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> new Money(Long.MIN_VALUE, CAD).negated()).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void formatsWithTheCurrencysDecimals() {
        assertThat(new Money(2550, ETB)).hasToString("25.50 ETB");
        assertThat(new Money(-5, USD)).hasToString("-0.05 USD");
        assertThat(new Money(2550, JPY)).hasToString("2550 JPY");
    }

    @Test
    void parsesCurrencyCodesInAnyCase() {
        assertThat(CurrencyCode.parse("etb")).isEqualTo(ETB);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CurrencyCode.parse("XXX"))
                .withMessage("Unsupported currency: 'XXX'");
    }

    private static Money decimal(String amount, CurrencyCode currency) {
        return Money.ofDecimal(new BigDecimal(amount), currency);
    }
}
