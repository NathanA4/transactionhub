package com.transactionhub.engine.fees;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import org.junit.jupiter.api.Test;

class FeeScheduleTest {

    private final FeeSchedule fees = new FeeSchedule(290, "CAD:30,JPY:40");

    @Test
    void percentagePlusFlatAmount() {
        // 2.9% of $100.00 is $2.90, plus 30 cents
        assertThat(fees.feeFor(cad(10_000))).isEqualTo(cad(320));
    }

    @Test
    void roundsHalfUp() {
        // 2.9% of 50 cents is 1.45, so 1; of 150 is 4.35, so 4; of 1550 is 44.95, so 45
        assertThat(fees.feeFor(cad(50))).isEqualTo(cad(31));
        assertThat(fees.feeFor(cad(150))).isEqualTo(cad(34));
        assertThat(fees.feeFor(cad(1_550))).isEqualTo(cad(75));
    }

    @Test
    void yenHasNoDecimals() {
        // 2.9% of 1000 yen is 29, plus 40
        assertThat(fees.feeFor(new Money(1_000, CurrencyCode.JPY))).isEqualTo(new Money(69, CurrencyCode.JPY));
    }

    @Test
    void neverMoreThanTheCapturedAmount() {
        assertThat(fees.feeFor(cad(10))).isEqualTo(cad(10));
        assertThat(fees.feeFor(cad(1))).isEqualTo(cad(1));
    }

    @Test
    void currenciesWithoutAFlatAmountOnlyPayThePercentage() {
        assertThat(fees.feeFor(new Money(10_000, CurrencyCode.USD))).isEqualTo(new Money(290, CurrencyCode.USD));
    }

    @Test
    void rejectsBadSettings() {
        assertThatThrownBy(() -> new FeeSchedule(10_001, "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FeeSchedule(290, "CAD:-1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FeeSchedule(290, "CAD")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FeeSchedule(290, "XYZ:30")).isInstanceOf(RuntimeException.class);
    }

    private static Money cad(long cents) {
        return new Money(cents, CurrencyCode.CAD);
    }
}
