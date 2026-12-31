package com.transactionhub.engine.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.ledger.JournalEntry.Line;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import com.transactionhub.engine.support.TestUsers;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

// not @Transactional: the balance check only runs at commit, so these have to commit for real
@IntegrationTest
class JournalTest {

    @Autowired
    private Journal journal;

    @Autowired
    private LedgerAccounts ledgerAccounts;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private MockMvc mockMvc;

    private UUID merchantId;
    private LedgerAccount clearing;
    private LedgerAccount pending;

    @BeforeEach
    void setUp() {
        merchantId = newMerchant();
        clearing = ledgerAccounts.platformAccount(AccountType.GATEWAY_CLEARING, CurrencyCode.CAD);
        pending = ledgerAccounts.merchantAccount(merchantId, AccountType.MERCHANT_PENDING, CurrencyCode.CAD);
    }

    @Test
    void postsABalancedEntry() {
        UUID paymentId = UUID.randomUUID();

        JournalEntry entry = capture(paymentId, 2500);

        assertThat(entry.kind()).isEqualTo(EntryKind.PAYMENT_CAPTURE);
        assertThat(entry.referenceId()).isEqualTo(paymentId);
        assertThat(entry.currency()).isEqualTo(CurrencyCode.CAD);
        assertThat(entry.lines()).extracting(l -> l.accountType() + " " + l.side() + " " + l.amount())
                .containsExactly("GATEWAY_CLEARING DEBIT 2500", "MERCHANT_PENDING CREDIT 2500");
    }

    @Test
    void postingTheSameThingTwiceBooksItOnce() {
        UUID paymentId = UUID.randomUUID();

        JournalEntry first = capture(paymentId, 2500);
        JournalEntry second = capture(paymentId, 2500);

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(linesFor(paymentId)).isEqualTo(2);
    }

    @Test
    void racingPostsBookItOnce() throws Exception {
        UUID paymentId = UUID.randomUUID();
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UUID>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return capture(paymentId, 700).id();
                }));
            }
            start.countDown();
            List<UUID> ids = new ArrayList<>();
            for (Future<UUID> result : results) {
                ids.add(result.get());
            }

            assertThat(ids).containsOnly(ids.getFirst());
            assertThat(linesFor(paymentId)).isEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsEntriesThatDontAddUp() {
        assertThatThrownBy(() -> post(Line.debit(clearing, 2500), Line.credit(pending, 2400)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("don't match");
        assertThatThrownBy(() -> post(Line.debit(clearing, 2500)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("two lines");
        assertThatThrownBy(() -> post(Line.debit(clearing, 0), Line.credit(pending, 0)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("positive");
    }

    @Test
    void rejectsAccountsInAnotherCurrency() {
        LedgerAccount usd = ledgerAccounts.merchantAccount(merchantId, AccountType.MERCHANT_PENDING, CurrencyCode.USD);

        assertThatThrownBy(() -> post(Line.debit(clearing, 100), Line.credit(usd, 100)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("isn't a CAD account");
    }

    @Test
    void databaseRejectsAnUnbalancedEntryAtCommit() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx -> {
            UUID entry = insertEntry("CAD");
            insertLine(entry, 1, clearing.getId(), "DEBIT", 500);
            insertLine(entry, 2, pending.getId(), "CREDIT", 400);
        })).rootCause().hasMessageContaining("is not balanced");
    }

    @Test
    void databaseRejectsAnEntryWithNoLines() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx -> insertEntry("CAD")))
                .rootCause().hasMessageContaining("is not balanced");
    }

    @Test
    void databaseRejectsALineInAnotherCurrency() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx -> {
            UUID entry = insertEntry("USD");
            insertLine(entry, 1, clearing.getId(), "DEBIT", 500);
        })).rootCause().hasMessageContaining("currency does not match");
    }

    @Test
    void databaseWontChangeLinesOnceWritten() {
        UUID paymentId = UUID.randomUUID();
        UUID entryId = capture(paymentId, 900).id();

        assertThatThrownBy(() -> jdbc.update("UPDATE journal_lines SET amount = 1 WHERE entry_id = ?", entryId))
                .rootCause().hasMessageContaining("journal_lines is append-only");
    }

    @Test
    void databaseWontDeleteEntries() {
        UUID entryId = capture(UUID.randomUUID(), 900).id();

        assertThatThrownBy(() -> jdbc.update("DELETE FROM journal_entries WHERE id = ?", entryId))
                .rootCause().hasMessageContaining("journal_entries is append-only");
    }

    @Test
    void apiListsOnlyEntriesTouchingYourAccounts() throws Exception {
        UUID older = UUID.randomUUID();
        UUID newer = UUID.randomUUID();
        capture(older, 1000);
        capture(newer, 2000);
        UUID someoneElse = newMerchant();

        mockMvc.perform(get("/v1/ledger/entries").with(TestUsers.signedIn(merchantId, UserRole.VIEWER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].reference_id").value(newer.toString()))
                .andExpect(jsonPath("$.data[0].kind").value("PAYMENT_CAPTURE"))
                .andExpect(jsonPath("$.data[0].lines[1].account_type").value("MERCHANT_PENDING"))
                .andExpect(jsonPath("$.data[0].lines[1].side").value("CREDIT"))
                .andExpect(jsonPath("$.data[0].lines[1].amount").value(2000))
                .andExpect(jsonPath("$.data[1].reference_id").value(older.toString()));

        mockMvc.perform(get("/v1/ledger/entries").with(TestUsers.signedIn(someoneElse, UserRole.VIEWER)))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void apiChecksTheLimit() throws Exception {
        mockMvc.perform(get("/v1/ledger/entries?limit=0").with(TestUsers.signedIn(merchantId, UserRole.VIEWER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("limit"));
    }

    private JournalEntry capture(UUID paymentId, long amount) {
        return journal.post(EntryKind.PAYMENT_CAPTURE, paymentId, CurrencyCode.CAD, "Captured payment",
                List.of(Line.debit(clearing, amount), Line.credit(pending, amount)));
    }

    private JournalEntry post(Line... lines) {
        return journal.post(EntryKind.PAYMENT_CAPTURE, UUID.randomUUID(), CurrencyCode.CAD, null, List.of(lines));
    }

    private long linesFor(UUID referenceId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM journal_lines l JOIN journal_entries e ON e.id = l.entry_id
                WHERE e.reference_id = ?""", Long.class, referenceId);
    }

    private UUID insertEntry(String currency) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO journal_entries (id, kind, reference_id, currency, created_at)
                VALUES (?, 'PAYMENT_CAPTURE', ?, ?, now())""", id, UUID.randomUUID(), currency);
        return id;
    }

    private void insertLine(UUID entryId, int number, UUID accountId, String side, long amount) {
        jdbc.update("""
                INSERT INTO journal_lines (id, entry_id, line_number, account_id, side, amount)
                VALUES (?, ?, ?, ?, ?, ?)""", UUID.randomUUID(), entryId, number, accountId, side, amount);
    }

    private UUID newMerchant() {
        return merchants.saveAndFlush(new Merchant("Journal Shop " + UUID.randomUUID(), CurrencyCode.CAD)).getId();
    }
}
