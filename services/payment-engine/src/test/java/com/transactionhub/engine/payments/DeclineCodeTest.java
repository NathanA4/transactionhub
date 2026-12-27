package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

class DeclineCodeTest {

    @ParameterizedTest
    @CsvSource({
        "card_declined, CARD_DECLINED",
        "insufficient_funds, INSUFFICIENT_FUNDS",
        "expired_card, EXPIRED_CARD",
        "unknown_test_card, INVALID_PAYMENT_METHOD",
        "real_card_number, INVALID_PAYMENT_METHOD",
        "do_not_honor, GENERIC_DECLINE",
        "CARD_DECLINED, GENERIC_DECLINE",
        "'', GENERIC_DECLINE"
    })
    void gatewayCodesMapOntoOurOwn(String gatewayCode, DeclineCode expected) {
        assertThat(DeclineCode.fromGateway(gatewayCode)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullSource
    void noCodeIsAGenericDecline(String gatewayCode) {
        assertThat(DeclineCode.fromGateway(gatewayCode)).isEqualTo(DeclineCode.GENERIC_DECLINE);
    }

    @ParameterizedTest
    @EnumSource(DeclineCode.class)
    void everyCodeHasAMessageAndALowercaseName(DeclineCode code) {
        assertThat(code.message()).isNotBlank();
        assertThat(code.code()).isEqualTo(code.name().toLowerCase());
    }
}
