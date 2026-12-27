package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.support.IntegrationTest;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class PaymentIntentTest {

    @Autowired
    private PaymentIntentService service;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private PaymentIntentRepository paymentIntents;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID merchantId;

    @BeforeEach
    void createMerchant() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
    }

    @Test
    void storesAndReloadsANewPayment() {
        PaymentIntent saved = create(new Money(2550, CurrencyCode.ETB), "  Coffee beans ");

        PaymentIntent found = service.get(merchantId, saved.getId());

        assertThat(found).isNotSameAs(saved);
        assertThat(found.getMerchantId()).isEqualTo(merchantId);
        assertThat(found.getAmount()).isEqualTo(new Money(2550, CurrencyCode.ETB));
        assertThat(found.getStatus()).isEqualTo(PaymentIntentStatus.REQUIRES_CONFIRMATION);
        assertThat(found.getDescription()).isEqualTo("Coffee beans");
        assertThat(found.getCreatedAt()).isEqualTo(saved.getCreatedAt());
    }

    @Test
    void twoRequestsWorkingFromTheSameOldStatusCannotBothWin() {
        UUID id = create(new Money(100, CurrencyCode.CAD), null).getId();
        // Each copy is loaded with its history, as it would be inside its own request.
        PaymentIntent first = paymentIntents.findById(id).orElseThrow();
        first.getHistory().size();
        entityManager.detach(first);
        PaymentIntent second = paymentIntents.findById(id).orElseThrow();
        second.getHistory().size();
        entityManager.detach(second);

        first.transitionTo(PaymentIntentStatus.CANCELED);
        paymentIntents.saveAndFlush(first);
        second.transitionTo(PaymentIntentStatus.PROCESSING);

        assertThatThrownBy(() -> paymentIntents.saveAndFlush(second))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        entityManager.clear();
        assertThat(service.get(merchantId, id).getStatus()).isEqualTo(PaymentIntentStatus.CANCELED);
    }

    @Test
    void blankDescriptionIsStoredAsNone() {
        assertThat(create(new Money(100, CurrencyCode.CAD), "  ").getDescription()).isNull();
    }

    @Test
    void anotherMerchantsPaymentIsNotFound() {
        PaymentIntent payment = create(new Money(100, CurrencyCode.CAD), null);
        UUID otherMerchant = merchants.saveAndFlush(new Merchant("Other Shop", CurrencyCode.CAD)).getId();

        assertThatThrownBy(() -> service.get(otherMerchant, payment.getId()))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.status().value()).isEqualTo(404));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void rejectsAmountsThatAreNotPositive(long amount) {
        assertThatThrownBy(() -> service.create(merchantId, new Money(amount, CurrencyCode.CAD), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAnAmountAboveTheLimit() {
        assertThatThrownBy(() -> service.create(merchantId, new Money(PaymentIntent.MAX_AMOUNT + 1, CurrencyCode.CAD), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> insert(PaymentIntent.MAX_AMOUNT + 1, "DECLINED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payment_intents_amount_max");
    }

    @Test
    void databaseRejectsAnAmountThatIsNotPositive() {
        assertThatThrownBy(() -> insert(0, "DECLINED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payment_intents_amount_positive");
    }

    @Test
    void databaseRejectsAnUnknownStatus() {
        assertThatThrownBy(() -> insert(100, "PAID"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payment_intents_status_valid");
    }

    @ParameterizedTest
    @EnumSource(PaymentIntentStatus.class)
    void databaseAcceptsEveryStatus(PaymentIntentStatus status) {
        assertThat(insert(100, status.name())).isEqualTo(1);
    }

    private PaymentIntent create(Money amount, String description) {
        PaymentIntent payment = service.create(merchantId, amount, description);
        entityManager.flush();
        entityManager.clear();
        return payment;
    }

    private int insert(long amount, String status) {
        // Only the waiting statuses carry a deadline.
        boolean waiting = status.equals("REQUIRES_CONFIRMATION") || status.equals("REQUIRES_CAPTURE");
        // Only a succeeded one says what it captured, and a declined one always says why.
        boolean succeeded = status.equals("SUCCEEDED");
        return jdbc.update("""
                INSERT INTO payment_intents (id, merchant_id, amount, currency, status, capture_method, created_at,
                        expires_at, amount_captured, captured_at, decline_code, version)
                VALUES (?, ?, ?, 'CAD', ?, 'AUTOMATIC', now(), CASE WHEN ? THEN now() + INTERVAL '1 day' END,
                        CASE WHEN ? THEN ? END, CASE WHEN ? THEN now() END, CASE WHEN ? THEN 'CARD_DECLINED' END, 0)
                """, UUID.randomUUID(), merchantId, amount, status, waiting, succeeded, amount, succeeded,
                status.equals("DECLINED"));
    }
}
