package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class PaymentExpiryTest {

    private static final Instant LONG_AGO = Instant.parse("2020-01-01T00:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private PaymentIntentService payments;

    @Autowired
    private PaymentExpiryService expiry;

    @Autowired
    private PaymentIntentRepository paymentIntents;

    @Autowired
    private EntityManager entityManager;

    private UUID merchantId;

    @BeforeEach
    void createMerchant() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
    }

    @Test
    void aNewPaymentHasADayToBeConfirmed() {
        PaymentIntent payment = reload(newPayment());

        assertThat(Duration.between(payment.getCreatedAt(), payment.getExpiresAt())).isEqualTo(Duration.ofHours(24));
    }

    @Test
    void theDeadlineIsInTheResponse() throws Exception {
        UUID id = newPayment();

        mockMvc.perform(get("/v1/payment-intents/{id}", id).with(user()))
                .andExpect(jsonPath("$.expires_at").exists());
    }

    @Test
    void aPaymentPastItsDeadlineExpires() throws Exception {
        UUID id = newPayment();
        setDeadline(id, LONG_AGO);

        expiry.expireDue(Instant.now());

        PaymentIntent payment = reload(id);
        assertThat(payment.getStatus()).isEqualTo(PaymentIntentStatus.EXPIRED);
        assertThat(payment.getExpiresAt()).isNull();
        mockMvc.perform(get("/v1/payment-intents/{id}/history", id).with(user()))
                .andExpect(jsonPath("$.data[1].to_status").value("EXPIRED"));
    }

    @Test
    void aPaymentBeforeItsDeadlineIsLeftAlone() {
        UUID id = newPayment();

        expiry.expireDue(Instant.now());

        assertThat(reload(id).getStatus()).isEqualTo(PaymentIntentStatus.REQUIRES_CONFIRMATION);
    }

    @Test
    void anApprovedPaymentGetsAWeekToBeCaptured() {
        UUID id = newPayment();
        PaymentIntent payment = paymentIntents.findById(id).orElseThrow();
        payment.transitionTo(PaymentIntentStatus.PROCESSING);
        assertThat(payment.getExpiresAt()).isNull();

        payment.transitionTo(PaymentIntentStatus.REQUIRES_CAPTURE);
        Instant changedAt = payment.getHistory().get(2).getChangedAt();
        assertThat(payment.getExpiresAt()).isEqualTo(changedAt.plus(Duration.ofDays(7)));
    }

    @Test
    void anUncapturedPaymentExpiresToo() {
        UUID id = newPayment();
        PaymentIntent payment = paymentIntents.findById(id).orElseThrow();
        payment.transitionTo(PaymentIntentStatus.PROCESSING);
        payment.transitionTo(PaymentIntentStatus.REQUIRES_CAPTURE);
        entityManager.flush();
        setDeadline(id, LONG_AGO);

        expiry.expireDue(Instant.now());

        assertThat(reload(id).getStatus()).isEqualTo(PaymentIntentStatus.EXPIRED);
    }

    @Test
    void aCanceledPaymentHasNoDeadline() throws Exception {
        UUID id = newPayment();
        mockMvc.perform(post("/v1/payment-intents/{id}/cancel", id).with(user()))
                .andExpect(jsonPath("$.expires_at").doesNotExist());
    }

    @Test
    void anExpiredPaymentCannotBeCanceled() throws Exception {
        UUID id = newPayment();
        setDeadline(id, LONG_AGO);
        expiry.expireDue(Instant.now());
        entityManager.clear();

        mockMvc.perform(post("/v1/payment-intents/{id}/cancel", id).with(user()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("payment_intent_unexpected_state"));
    }

    @Test
    void aPaymentCannotExpireEarly() {
        PaymentIntent payment = reload(newPayment());

        assertThatThrownBy(() -> payment.expire(Instant.now())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theDatabaseRequiresADeadlineWhileWaiting() {
        UUID id = newPayment();

        assertThatThrownBy(() -> entityManager
                .createNativeQuery("UPDATE payment_intents SET expires_at = NULL WHERE id = :id")
                .setParameter("id", id)
                .executeUpdate())
                .hasMessageContaining("payment_intents_expiry_matches_status");
    }

    private UUID newPayment() {
        UUID id = payments.create(merchantId, new Money(1000, CurrencyCode.CAD), null).getId();
        entityManager.flush();
        entityManager.clear();
        return id;
    }

    private void setDeadline(UUID id, Instant deadline) {
        entityManager.createNativeQuery("UPDATE payment_intents SET expires_at = :deadline WHERE id = :id")
                .setParameter("deadline", deadline)
                .setParameter("id", id)
                .executeUpdate();
        entityManager.clear();
    }

    private PaymentIntent reload(UUID id) {
        entityManager.flush();
        entityManager.clear();
        return paymentIntents.findById(id).orElseThrow();
    }

    private RequestPostProcessor user() {
        AuthenticatedUser user = new AuthenticatedUser(UUID.randomUUID(), merchantId, "user@example.com", "Test User",
                UserRole.OWNER);
        return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
                UserRole.OWNER.permissions().stream().map(p -> new SimpleGrantedAuthority(p.name())).toList()));
    }
}
