package com.transactionhub.engine.ledger;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.ledger.AccountType.Side;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// worked out from the journal every time, there's no stored balance that could drift
@Service
public class Balances {

    public record Balance(CurrencyCode currency, long pending, long available) {}

    private final JdbcTemplate jdbc;

    Balances(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<Balance> forMerchant(UUID merchantId) {
        Map<CurrencyCode, long[]> totals = new TreeMap<>();
        jdbc.query("""
                SELECT a.type, a.currency,
                       coalesce(sum(l.amount) FILTER (WHERE l.side = 'DEBIT'), 0) AS debits,
                       coalesce(sum(l.amount) FILTER (WHERE l.side = 'CREDIT'), 0) AS credits
                FROM ledger_accounts a LEFT JOIN journal_lines l ON l.account_id = a.id
                WHERE a.merchant_id = ?
                GROUP BY a.type, a.currency""", rs -> {
            AccountType type = AccountType.valueOf(rs.getString("type"));
            long debits = rs.getLong("debits");
            long credits = rs.getLong("credits");
            long balance = type.normalBalance() == Side.CREDIT ? credits - debits : debits - credits;
            long[] row = totals.computeIfAbsent(CurrencyCode.valueOf(rs.getString("currency")), c -> new long[2]);
            row[type == AccountType.MERCHANT_PENDING ? 0 : 1] += balance;
        }, merchantId);
        return totals.entrySet().stream().map(e -> new Balance(e.getKey(), e.getValue()[0], e.getValue()[1])).toList();
    }
}
