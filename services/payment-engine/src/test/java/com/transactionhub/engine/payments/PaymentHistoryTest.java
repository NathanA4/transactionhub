package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class PaymentHistoryTest {

    @Autowired
    private PaymentIntentService service;

    @Autowired
    private PaymentIntentRepository paymentIntents;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    private UUID merchantId;

    @BeforeEach
    void createMerchant() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
    }

    @Test
    void aNewPaymentStartsWithItsCreation() {
        UUID id = newPayment();

        assertThat(service.history(merchantId, id))
                .extracting(PaymentStatusChange::getSequence, PaymentStatusChange::getFromStatus,
                        PaymentStatusChange::getToStatus)
                .containsExactly(tuple(1, null, PaymentIntentStatus.REQUIRES_CONFIRMATION));
    }

    @Test
    void everyStatusChangeIsRecordedInOrder() {
        UUID id = newPayment();
        move(id, PaymentIntentStatus.PROCESSING);
        move(id, PaymentIntentStatus.REQUIRES_CAPTURE);
        move(id, PaymentIntentStatus.SUCCEEDED);

        assertThat(service.history(merchantId, id))
                .extracting(PaymentStatusChange::getSequence, PaymentStatusChange::getFromStatus,
                        PaymentStatusChange::getToStatus)
                .containsExactly(
                        tuple(1, null, PaymentIntentStatus.REQUIRES_CONFIRMATION),
                        tuple(2, PaymentIntentStatus.REQUIRES_CONFIRMATION, PaymentIntentStatus.PROCESSING),
                        tuple(3, PaymentIntentStatus.PROCESSING, PaymentIntentStatus.REQUIRES_CAPTURE),
                        tuple(4, PaymentIntentStatus.REQUIRES_CAPTURE, PaymentIntentStatus.SUCCEEDED));
    }

    @Test
    void aRefusedMoveLeavesNoHistoryEntry() {
        UUID id = newPayment();

        assertThatThrownBy(() -> move(id, PaymentIntentStatus.SUCCEEDED));
        entityManager.clear();

        assertThat(service.history(merchantId, id)).hasSize(1);
    }

    @Test
    void historyCannotBeEdited() {
        UUID id = newPayment();

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE payment_status_changes SET to_status = 'SUCCEEDED' WHERE payment_intent_id = ?", id))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void historyCannotBeDeleted() {
        UUID id = newPayment();

        assertThatThrownBy(() -> jdbc.update("DELETE FROM payment_status_changes WHERE payment_intent_id = ?", id))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void theSameStepCannotBeRecordedTwice() {
        UUID id = newPayment();

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO payment_status_changes (id, payment_intent_id, sequence, from_status, to_status, changed_at)
                VALUES (?, ?, 1, NULL, 'REQUIRES_CONFIRMATION', now())
                """, UUID.randomUUID(), id))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("payment_status_changes_sequence_unique");
    }

    @Test
    void showsTheHistoryOverTheApi() throws Exception {
        UUID id = newPayment();
        move(id, PaymentIntentStatus.CANCELED);

        mockMvc.perform(get("/v1/payment-intents/{id}/history", id).with(user(merchantId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].from_status").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.data[0].to_status").value("REQUIRES_CONFIRMATION"))
                .andExpect(jsonPath("$.data[1].from_status").value("REQUIRES_CONFIRMATION"))
                .andExpect(jsonPath("$.data[1].to_status").value("CANCELED"))
                .andExpect(jsonPath("$.data[1].changed_at").exists());
    }

    @Test
    void anotherMerchantCannotSeeTheHistory() throws Exception {
        UUID id = newPayment();
        UUID other = merchants.saveAndFlush(new Merchant("Other Shop", CurrencyCode.CAD)).getId();

        mockMvc.perform(get("/v1/payment-intents/{id}/history", id).with(user(other)))
                .andExpect(status().isNotFound());
    }

    private UUID newPayment() {
        UUID id = service.create(merchantId, new Money(1000, CurrencyCode.CAD), null).getId();
        entityManager.flush();
        entityManager.clear();
        return id;
    }

    private void move(UUID id, PaymentIntentStatus next) {
        PaymentIntent payment = paymentIntents.findById(id).orElseThrow();
        payment.transitionTo(next);
        entityManager.flush();
        entityManager.clear();
    }

    private static RequestPostProcessor user(UUID merchantId) {
        AuthenticatedUser user = new AuthenticatedUser(
                UUID.randomUUID(), merchantId, "viewer@example.com", "Test Viewer", UserRole.VIEWER);
        return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
                UserRole.VIEWER.permissions().stream().map(p -> new SimpleGrantedAuthority(p.name())).toList()));
    }
}
