package com.transactionhub.engine.merchants;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.support.IntegrationTest;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class MerchantPersistenceTest {

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private UserRepository users;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void storesAndReloadsMerchant() {
        Merchant saved = merchant("  Test Shop ");
        entityManager.clear();

        Merchant found = merchants.findById(saved.getId()).orElseThrow();

        assertThat(found).isNotSameAs(saved);
        assertThat(found.getName()).isEqualTo("Test Shop");
        assertThat(found.getDefaultCurrency()).isEqualTo(CurrencyCode.CAD);
        assertThat(found.getStatus()).isEqualTo(MerchantStatus.ACTIVE);
        assertThat(found.getCreatedAt()).isEqualTo(saved.getCreatedAt());
        assertThat(found.getId().version()).isEqualTo(7);
    }

    @Test
    void persistsSuspension() {
        Merchant saved = merchant("Test Shop");
        saved.suspend();
        merchants.flush();
        entityManager.clear();

        assertThat(merchants.findById(saved.getId()).orElseThrow().getStatus()).isEqualTo(MerchantStatus.SUSPENDED);
    }

    @Test
    void databaseRejectsUnsupportedCurrency() {
        assertRejected("merchants_default_currency_fk",
                () -> jdbc.update("INSERT INTO merchants (id, name, default_currency, status, created_at)"
                        + " VALUES (?, 'Test Shop', 'XXX', 'ACTIVE', now())", UUID.randomUUID()));
    }

    @Test
    void rejectsBlankMerchantName() {
        assertRejected("merchants_name_not_blank", () -> merchants.saveAndFlush(new Merchant("   ", CurrencyCode.CAD)));
    }

    @Test
    void normalizesEmailAndFindsUserByIt() {
        User saved = user(merchant("Test Shop"), " Owner@Example.COM ");
        entityManager.clear();

        User found = users.findByEmail(User.normalizeEmail("OWNER@example.com")).orElseThrow();

        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getEmail()).isEqualTo("owner@example.com");
        assertThat(found.getRole()).isEqualTo(UserRole.OWNER);
    }

    @Test
    void rejectsDuplicateEmailAcrossMerchantsIgnoringCase() {
        user(merchant("First Shop"), "owner@example.com");
        Merchant second = merchant("Second Shop");

        assertRejected("users_email_unique", () -> user(second, "OWNER@example.com"));
    }

    @Test
    void databaseRejectsMixedCaseEmailWrittenOutsideTheApplication() {
        UUID merchantId = merchant("Test Shop").getId();

        assertRejected("users_email_lowercase", () -> insertUser(merchantId, "Owner@example.com", "OWNER"));
    }

    @Test
    void databaseRejectsUnknownRole() {
        UUID merchantId = merchant("Test Shop").getId();

        assertRejected("users_role_valid", () -> insertUser(merchantId, "owner@example.com", "SUPERUSER"));
    }

    @Test
    void databaseRejectsUserWithoutARealMerchant() {
        assertRejected("users_merchant_fk", () -> insertUser(UUID.randomUUID(), "owner@example.com", "OWNER"));
    }

    @Test
    void databaseRefusesToDeleteMerchantThatHasUsers() {
        Merchant merchant = merchant("Test Shop");
        user(merchant, "owner@example.com");

        assertRejected("users_merchant_fk",
                () -> jdbc.update("DELETE FROM merchants WHERE id = ?", merchant.getId()));
    }

    @Test
    void scopedLookupsDoNotCrossMerchants() {
        Merchant first = merchant("First Shop");
        Merchant second = merchant("Second Shop");
        User firstOwner = user(first, "first@example.com");
        User secondOwner = user(second, "second@example.com");

        assertThat(users.findByIdAndMerchantId(firstOwner.getId(), first.getId())).contains(firstOwner);
        assertThat(users.findByIdAndMerchantId(firstOwner.getId(), second.getId())).isEmpty();
        assertThat(users.findAllByMerchantIdOrderByCreatedAt(second.getId())).containsExactly(secondOwner);
    }

    private Merchant merchant(String name) {
        return merchants.saveAndFlush(new Merchant(name, CurrencyCode.CAD));
    }

    private User user(Merchant merchant, String email) {
        return users.saveAndFlush(new User(merchant, email, "Test Owner", UserRole.OWNER, "not-a-real-hash"));
    }

    private void insertUser(UUID merchantId, String email, String role) {
        jdbc.update("INSERT INTO users (id, merchant_id, email, full_name, role, created_at, password_hash)"
                + " VALUES (?, ?, ?, 'Test Owner', ?, now(), 'not-a-real-hash')", UUID.randomUUID(), merchantId, email, role);
    }

    private static void assertRejected(String constraint, ThrowingCallable write) {
        assertThatThrownBy(write)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }
}
