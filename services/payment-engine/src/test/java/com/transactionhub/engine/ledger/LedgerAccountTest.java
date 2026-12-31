package com.transactionhub.engine.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import com.transactionhub.engine.support.TestUsers;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

// not @Transactional so the race test commits for real
@IntegrationTest
class LedgerAccountTest {

    private static final String PASSWORD = "correct horse battery staple";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LedgerAccounts ledgerAccounts;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void signUpOpensPendingAndAvailableAccounts() throws Exception {
        String email = "ledger-" + UUID.randomUUID() + "@example.com";
        String body = mockMvc.perform(post("/v1/merchants").contentType(MediaType.APPLICATION_JSON).content("""
                        {"business_name": "Ledger Shop", "default_currency": "ETB", "full_name": "Test Owner",
                         "email": "%s", "password": "%s"}
                        """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID merchantId = UUID.fromString(JsonPath.read(body, "$.merchant.id"));

        assertThat(ledgerAccounts.forMerchant(merchantId))
                .extracting(LedgerAccount::getType, LedgerAccount::getCurrency)
                .containsExactlyInAnyOrder(
                        tuple(AccountType.MERCHANT_PENDING, CurrencyCode.ETB),
                        tuple(AccountType.MERCHANT_AVAILABLE, CurrencyCode.ETB));
    }

    @Test
    void changingCurrencyOpensAccountsForTheNewOne() throws Exception {
        String email = "ledger-" + UUID.randomUUID() + "@example.com";
        String body = mockMvc.perform(post("/v1/merchants").contentType(MediaType.APPLICATION_JSON).content("""
                        {"business_name": "Ledger Shop", "default_currency": "CAD", "full_name": "Test Owner",
                         "email": "%s", "password": "%s"}
                        """.formatted(email, PASSWORD)))
                .andReturn().getResponse().getContentAsString();
        UUID merchantId = UUID.fromString(JsonPath.read(body, "$.merchant.id"));
        String login = mockMvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, PASSWORD)))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(patch("/v1/merchant").header("Authorization", "Bearer " + JsonPath.read(login, "$.token"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"default_currency\": \"USD\"}"))
                .andExpect(status().isOk());

        assertThat(ledgerAccounts.forMerchant(merchantId)).hasSize(4)
                .extracting(LedgerAccount::getCurrency).containsOnly(CurrencyCode.CAD, CurrencyCode.USD);
    }

    @Test
    void askingTwiceGivesTheSameAccount() {
        UUID merchantId = newMerchant();
        LedgerAccount first = ledgerAccounts.merchantAccount(merchantId, AccountType.MERCHANT_PENDING, CurrencyCode.EUR);
        LedgerAccount second = ledgerAccounts.merchantAccount(merchantId, AccountType.MERCHANT_PENDING, CurrencyCode.EUR);

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(first.getMerchantId()).isEqualTo(merchantId);
    }

    @Test
    void platformAccountsAreSharedPerCurrency() {
        LedgerAccount fees = ledgerAccounts.platformAccount(AccountType.PLATFORM_FEES, CurrencyCode.GBP);

        assertThat(ledgerAccounts.platformAccount(AccountType.PLATFORM_FEES, CurrencyCode.GBP).getId())
                .isEqualTo(fees.getId());
        assertThat(ledgerAccounts.platformAccount(AccountType.PLATFORM_FEES, CurrencyCode.JPY).getId())
                .isNotEqualTo(fees.getId());
        assertThat(fees.getMerchantId()).isNull();
    }

    @Test
    void accountsMustMatchTheirOwner() {
        UUID merchantId = newMerchant();

        assertThatThrownBy(() -> ledgerAccounts.merchantAccount(merchantId, AccountType.PLATFORM_FEES, CurrencyCode.USD))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ledgerAccounts.platformAccount(AccountType.MERCHANT_AVAILABLE, CurrencyCode.USD))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void databaseRejectsAMerchantBalanceWithoutAMerchant() {
        assertThatThrownBy(() -> insert(null, "MERCHANT_PENDING"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ledger_accounts_owner_matches_type");
    }

    @Test
    void databaseRejectsAPlatformAccountOwnedByAMerchant() {
        UUID merchantId = newMerchant();

        assertThatThrownBy(() -> insert(merchantId, "GATEWAY_CLEARING"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ledger_accounts_owner_matches_type");
    }

    @Test
    void databaseRejectsADuplicatePlatformAccount() {
        ledgerAccounts.platformAccount(AccountType.GATEWAY_CLEARING, CurrencyCode.AUD);

        // nulls count as equal here, otherwise platform accounts could be duplicated
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO ledger_accounts (id, merchant_id, type, currency, created_at)
                VALUES (?, NULL, 'GATEWAY_CLEARING', 'AUD', now())""", UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ledger_accounts_unique");
    }

    @Test
    void racingRequestsEndUpWithOneAccount() throws Exception {
        UUID merchantId = newMerchant();
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UUID>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                Callable<UUID> task = () -> {
                    start.await();
                    return ledgerAccounts.merchantAccount(merchantId, AccountType.MERCHANT_AVAILABLE, CurrencyCode.JPY)
                            .getId();
                };
                results.add(pool.submit(task));
            }
            start.countDown();
            List<UUID> ids = new ArrayList<>();
            for (Future<UUID> result : results) {
                ids.add(result.get());
            }

            assertThat(ids).containsOnly(ids.getFirst());
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM ledger_accounts
                    WHERE merchant_id = ? AND type = 'MERCHANT_AVAILABLE' AND currency = 'JPY'""",
                    Long.class, merchantId)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void apiListsOnlyYourOwnAccounts() throws Exception {
        UUID mine = newMerchant();
        UUID theirs = newMerchant();
        ledgerAccounts.openMerchantAccounts(mine, CurrencyCode.CAD);
        ledgerAccounts.openMerchantAccounts(theirs, CurrencyCode.CAD);

        mockMvc.perform(get("/v1/ledger/accounts").with(TestUsers.signedIn(mine, UserRole.VIEWER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].type").value("MERCHANT_AVAILABLE"))
                .andExpect(jsonPath("$.data[0].category").value("LIABILITY"))
                .andExpect(jsonPath("$.data[0].normal_balance").value("CREDIT"))
                .andExpect(jsonPath("$.data[0].currency").value("CAD"))
                .andExpect(jsonPath("$.data[1].type").value("MERCHANT_PENDING"));
    }

    @Test
    void apiNeedsSignIn() throws Exception {
        mockMvc.perform(get("/v1/ledger/accounts")).andExpect(status().isUnauthorized());
    }

    private UUID newMerchant() {
        return merchants.saveAndFlush(new Merchant("Ledger Shop " + UUID.randomUUID(), CurrencyCode.CAD)).getId();
    }

    private void insert(UUID merchantId, String type) {
        jdbc.update("""
                INSERT INTO ledger_accounts (id, merchant_id, type, currency, created_at)
                VALUES (?, ?, ?, 'USD', now())""", UUID.randomUUID(), merchantId, type);
    }
}
