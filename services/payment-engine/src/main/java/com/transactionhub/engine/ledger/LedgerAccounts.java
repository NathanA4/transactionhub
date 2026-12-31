package com.transactionhub.engine.ledger;

import com.transactionhub.engine.common.money.CurrencyCode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LedgerAccounts {

    private final LedgerAccountRepository accounts;
    private final JdbcTemplate jdbc;

    LedgerAccounts(LedgerAccountRepository accounts, JdbcTemplate jdbc) {
        this.accounts = accounts;
        this.jdbc = jdbc;
    }

    @Transactional
    public void openMerchantAccounts(UUID merchantId, CurrencyCode currency) {
        merchantAccount(merchantId, AccountType.MERCHANT_PENDING, currency);
        merchantAccount(merchantId, AccountType.MERCHANT_AVAILABLE, currency);
    }

    @Transactional
    public LedgerAccount merchantAccount(UUID merchantId, AccountType type, CurrencyCode currency) {
        if (merchantId == null || !type.merchantScoped()) {
            throw new IllegalArgumentException(type + " is not a merchant account");
        }
        return getOrCreate(merchantId, type, currency);
    }

    @Transactional
    public LedgerAccount platformAccount(AccountType type, CurrencyCode currency) {
        if (type.merchantScoped()) {
            throw new IllegalArgumentException(type + " belongs to a merchant");
        }
        return getOrCreate(null, type, currency);
    }

    @Transactional(readOnly = true)
    public List<LedgerAccount> forMerchant(UUID merchantId) {
        return accounts.findByMerchantIdOrderByCurrencyAscTypeAsc(merchantId);
    }

    // insert-if-missing first so two requests racing for the same account both end up with one row
    private LedgerAccount getOrCreate(UUID merchantId, AccountType type, CurrencyCode currency) {
        jdbc.update("""
                INSERT INTO ledger_accounts (id, merchant_id, type, currency, created_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT ON CONSTRAINT ledger_accounts_unique DO NOTHING""",
                UUID.randomUUID(), merchantId, type.name(), currency.name(),
                Timestamp.from(Instant.now().truncatedTo(ChronoUnit.MICROS)));
        return accounts.find(merchantId, type, currency).orElseThrow();
    }
}
