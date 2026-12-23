package com.transactionhub.engine.payments;

import static com.transactionhub.engine.payments.PaymentIntentStatus.CANCELED;
import static com.transactionhub.engine.payments.PaymentIntentStatus.DECLINED;
import static com.transactionhub.engine.payments.PaymentIntentStatus.EXPIRED;
import static com.transactionhub.engine.payments.PaymentIntentStatus.PROCESSING;
import static com.transactionhub.engine.payments.PaymentIntentStatus.REQUIRES_CAPTURE;
import static com.transactionhub.engine.payments.PaymentIntentStatus.REQUIRES_CONFIRMATION;
import static com.transactionhub.engine.payments.PaymentIntentStatus.SUCCEEDED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class PaymentIntentStatusTest {

    /** Written out by hand, separately from the enum, so a change to either one has to be deliberate. */
    private static final Map<PaymentIntentStatus, Set<PaymentIntentStatus>> ALLOWED = Map.of(
            REQUIRES_CONFIRMATION, EnumSet.of(PROCESSING, CANCELED, EXPIRED),
            PROCESSING, EnumSet.of(REQUIRES_CAPTURE, SUCCEEDED, DECLINED),
            REQUIRES_CAPTURE, EnumSet.of(SUCCEEDED, CANCELED, EXPIRED),
            SUCCEEDED, EnumSet.noneOf(PaymentIntentStatus.class),
            DECLINED, EnumSet.noneOf(PaymentIntentStatus.class),
            CANCELED, EnumSet.noneOf(PaymentIntentStatus.class),
            EXPIRED, EnumSet.noneOf(PaymentIntentStatus.class));

    static Stream<Arguments> everyPair() {
        return Stream.of(PaymentIntentStatus.values())
                .flatMap(from -> Stream.of(PaymentIntentStatus.values()).map(to -> Arguments.of(from, to)));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("everyPair")
    void allowsExactlyTheListedMoves(PaymentIntentStatus from, PaymentIntentStatus to) {
        assertThat(from.canMoveTo(to)).isEqualTo(ALLOWED.get(from).contains(to));
    }

    @Test
    void everyStatusIsCovered() {
        assertThat(ALLOWED.keySet()).containsExactlyInAnyOrder(PaymentIntentStatus.values());
    }

    @Test
    void finishedPaymentsGoNowhere() {
        assertThat(EnumSet.allOf(PaymentIntentStatus.class)).filteredOn(PaymentIntentStatus::isFinal)
                .containsExactlyInAnyOrder(SUCCEEDED, DECLINED, CANCELED, EXPIRED);
    }

    @Test
    void noStatusMovesToItself() {
        for (PaymentIntentStatus status : PaymentIntentStatus.values()) {
            assertThat(status.canMoveTo(status)).as(status.name()).isFalse();
        }
    }

    @Test
    void aPaymentFollowsTheHappyPath() {
        PaymentIntent payment = newPayment();

        payment.transitionTo(PROCESSING);
        payment.transitionTo(REQUIRES_CAPTURE);
        payment.transitionTo(SUCCEEDED);

        assertThat(payment.getStatus()).isEqualTo(SUCCEEDED);
    }

    @Test
    void anIllegalMoveIsAConflictAndChangesNothing() {
        PaymentIntent payment = newPayment();

        assertThatThrownBy(() -> payment.transitionTo(SUCCEEDED))
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.status().value()).isEqualTo(409);
                    assertThat(ex.code()).isEqualTo("payment_intent_unexpected_state");
                    assertThat(ex.getMessage()).isEqualTo("This payment is REQUIRES_CONFIRMATION and cannot become SUCCEEDED");
                });
        assertThat(payment.getStatus()).isEqualTo(REQUIRES_CONFIRMATION);
    }

    @Test
    void aCanceledPaymentCannotBeRevived() {
        PaymentIntent payment = newPayment();
        payment.transitionTo(CANCELED);

        for (PaymentIntentStatus next : PaymentIntentStatus.values()) {
            assertThatThrownBy(() -> payment.transitionTo(next)).isInstanceOf(ApiException.class);
        }
    }

    private static PaymentIntent newPayment() {
        return new PaymentIntent(UUID.randomUUID(), new Money(1000, CurrencyCode.CAD), null);
    }
}
