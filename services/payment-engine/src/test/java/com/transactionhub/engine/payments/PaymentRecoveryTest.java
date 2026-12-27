package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.gateway.GatewayClient;
import com.transactionhub.engine.gateway.GatewayException;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.support.IntegrationTest;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/** Time is moved forward by passing a later "now", since the history that records times cannot be edited. */
@IntegrationTest
@Transactional
class PaymentRecoveryTest {

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private PaymentIntentService payments;

    @Autowired
    private PaymentIntentRepository paymentIntents;

    @Autowired
    private PaymentRecoveryService recovery;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private GatewayClient gateway;

    private UUID merchantId;

    @BeforeEach
    void createMerchant() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
    }

    @Test
    void aDecisionTheGatewayAlreadyMadeIsApplied() {
        UUID id = stuckPayment(CaptureMethod.AUTOMATIC);
        when(gateway.find(id.toString())).thenReturn(Optional.of(answer(id, GatewayAuthorization.Status.APPROVED, null)));

        recoverOne(id, minutesLater(2));

        PaymentIntent payment = reload(id);
        assertThat(payment.getStatus()).isEqualTo(PaymentIntentStatus.SUCCEEDED);
        assertThat(payment.getGatewayAuthorizationId()).isEqualTo("auth_late");
        verify(gateway, never()).authorize(anyString(), anyLong(), anyString(), anyString());
    }

    @Test
    void aLateDeclineIsApplied() {
        UUID id = stuckPayment(CaptureMethod.AUTOMATIC);
        when(gateway.find(id.toString()))
                .thenReturn(Optional.of(answer(id, GatewayAuthorization.Status.DECLINED, "insufficient_funds")));

        recoverOne(id, minutesLater(2));

        assertThat(reload(id).getDeclineCode()).isEqualTo(DeclineCode.INSUFFICIENT_FUNDS);
    }

    @Test
    void aManualPaymentEndsUpWaitingForCapture() {
        UUID id = stuckPayment(CaptureMethod.MANUAL);
        when(gateway.find(id.toString())).thenReturn(Optional.of(answer(id, GatewayAuthorization.Status.APPROVED, null)));

        recoverOne(id, minutesLater(2));

        assertThat(reload(id).getStatus()).isEqualTo(PaymentIntentStatus.REQUIRES_CAPTURE);
    }

    @Test
    void aRequestTheGatewayNeverGotIsSentAgainWithTheSameReference() {
        UUID id = stuckPayment(CaptureMethod.AUTOMATIC);
        when(gateway.find(id.toString())).thenReturn(Optional.empty());
        when(gateway.authorize(id.toString(), 1500, "CAD", "tok_visa"))
                .thenReturn(answer(id, GatewayAuthorization.Status.APPROVED, null));

        recoverOne(id, minutesLater(2));

        assertThat(reload(id).getStatus()).isEqualTo(PaymentIntentStatus.SUCCEEDED);
    }

    @Test
    void aGatewayThatIsStillDownLeavesItForNextTime() {
        UUID id = stuckPayment(CaptureMethod.AUTOMATIC);
        when(gateway.find(id.toString())).thenThrow(
                new GatewayException(GatewayException.Kind.UNAVAILABLE, null, "Gateway could not be reached", null));

        assertThat(recovery.recover(id, minutesLater(2))).isEqualTo(PaymentRecoveryService.Outcome.STILL_PROCESSING);
        assertThat(reload(id).getStatus()).isEqualTo(PaymentIntentStatus.PROCESSING);
    }

    @Test
    void aRetryTheGatewayRejectsIsDeclined() {
        UUID id = stuckPayment(CaptureMethod.AUTOMATIC);
        when(gateway.find(id.toString())).thenReturn(Optional.empty());
        when(gateway.authorize(eq(id.toString()), anyLong(), anyString(), anyString())).thenThrow(
                new GatewayException(GatewayException.Kind.REJECTED, "unknown_test_card", "Unknown test card", null));

        recoverOne(id, minutesLater(2));

        assertThat(reload(id).getDeclineCode()).isEqualTo(DeclineCode.INVALID_PAYMENT_METHOD);
    }

    @Test
    void afterAnHourWithNoDecisionItGivesUp() {
        UUID id = stuckPayment(CaptureMethod.AUTOMATIC);
        when(gateway.find(id.toString())).thenReturn(Optional.empty());

        assertThat(recovery.recover(id, minutesLater(61))).isEqualTo(PaymentRecoveryService.Outcome.GAVE_UP);

        PaymentIntent payment = reload(id);
        assertThat(payment.getStatus()).isEqualTo(PaymentIntentStatus.DECLINED);
        assertThat(payment.getDeclineCode()).isEqualTo(DeclineCode.GENERIC_DECLINE);
        verify(gateway, never()).authorize(anyString(), anyLong(), anyString(), anyString());
    }

    @Test
    void aConfirmStillWaitingOnItsAnswerIsLeftAlone() {
        UUID id = stuckPayment(CaptureMethod.AUTOMATIC);

        assertThat(paymentIntents.findIdsProcessingSince(Instant.now().minus(Duration.ofSeconds(30)),
                Limit.of(500))).doesNotContain(id);
        verify(gateway, never()).find(id.toString());
    }

    @Test
    void finishedPaymentsAreNotTouched() {
        UUID id = stuckPayment(CaptureMethod.AUTOMATIC);
        PaymentIntent payment = paymentIntents.findById(id).orElseThrow();
        payment.decline(DeclineCode.CARD_DECLINED);
        entityManager.flush();
        entityManager.clear();

        assertThat(recovery.recover(id, minutesLater(2))).isEqualTo(PaymentRecoveryService.Outcome.SKIPPED);
        verify(gateway, never()).find(anyString());
    }

    @Test
    void theSweepFindsStuckPayments() {
        UUID id = stuckPayment(CaptureMethod.AUTOMATIC);
        when(gateway.find(anyString())).thenReturn(Optional.empty());
        when(gateway.find(id.toString())).thenReturn(Optional.of(answer(id, GatewayAuthorization.Status.APPROVED, null)));

        recovery.recoverStuck(minutesLater(2));

        assertThat(reload(id).getStatus()).isEqualTo(PaymentIntentStatus.SUCCEEDED);
    }

    /** Confirmed, then the gateway call never came back. */
    private UUID stuckPayment(CaptureMethod captureMethod) {
        UUID id = payments.create(merchantId, new Money(1500, CurrencyCode.CAD), null, captureMethod).getId();
        PaymentIntent payment = paymentIntents.findById(id).orElseThrow();
        payment.startConfirmation("tok_visa");
        entityManager.flush();
        entityManager.clear();
        return id;
    }

    private void recoverOne(UUID id, Instant now) {
        assertThat(recovery.recover(id, now)).isEqualTo(PaymentRecoveryService.Outcome.RESOLVED);
    }

    private static Instant minutesLater(long minutes) {
        return Instant.now().plus(Duration.ofMinutes(minutes));
    }

    private static GatewayAuthorization answer(UUID id, GatewayAuthorization.Status status, String declineCode) {
        return new GatewayAuthorization("auth_late", id.toString(), 1500, "CAD", status, declineCode, Instant.now());
    }

    private PaymentIntent reload(UUID id) {
        entityManager.flush();
        entityManager.clear();
        return paymentIntents.findById(id).orElseThrow();
    }
}
