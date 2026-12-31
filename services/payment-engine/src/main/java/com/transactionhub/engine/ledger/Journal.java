package com.transactionhub.engine.ledger;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.ledger.AccountType.Side;
import com.transactionhub.engine.ledger.JournalEntry.Line;
import com.transactionhub.engine.ledger.JournalEntry.PostedLine;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// entries are never changed after they're written, mistakes get fixed with a new entry
@Service
public class Journal {

    private final JdbcTemplate jdbc;
    private final LedgerAccountRepository accounts;

    Journal(JdbcTemplate jdbc, LedgerAccountRepository accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    /** Posting the same kind and reference again returns the entry that's already there. */
    @Transactional
    public JournalEntry post(EntryKind kind, UUID referenceId, CurrencyCode currency, String description,
            List<Line> lines) {
        checkBalanced(currency, lines);

        UUID id = UUID.randomUUID();
        int inserted = jdbc.update("""
                INSERT INTO journal_entries (id, kind, reference_id, currency, description, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT ON CONSTRAINT journal_entries_once_per_reference DO NOTHING""",
                id, kind.name(), referenceId, currency.name(), description,
                Timestamp.from(Instant.now().truncatedTo(ChronoUnit.MICROS)));
        if (inserted == 1) {
            for (int i = 0; i < lines.size(); i++) {
                Line line = lines.get(i);
                jdbc.update("""
                        INSERT INTO journal_lines (id, entry_id, line_number, account_id, side, amount)
                        VALUES (?, ?, ?, ?, ?, ?)""",
                        UUID.randomUUID(), id, i + 1, line.accountId(), line.side().name(), line.amount());
            }
        }
        return find(kind, referenceId);
    }

    @Transactional(readOnly = true)
    public JournalEntry find(EntryKind kind, UUID referenceId) {
        return jdbc.query("SELECT * FROM journal_entries WHERE kind = ? AND reference_id = ?",
                this::entry, kind.name(), referenceId).getFirst();
    }

    /** Newest first, any entry that touches one of the merchant's accounts. */
    @Transactional(readOnly = true)
    public List<JournalEntry> forMerchant(UUID merchantId, int limit) {
        return jdbc.query("""
                SELECT e.* FROM journal_entries e
                WHERE EXISTS (SELECT 1 FROM journal_lines l JOIN ledger_accounts a ON a.id = l.account_id
                              WHERE l.entry_id = e.id AND a.merchant_id = ?)
                ORDER BY e.created_at DESC, e.id DESC
                LIMIT ?""", this::entry, merchantId, limit);
    }

    private void checkBalanced(CurrencyCode currency, List<Line> lines) {
        if (lines.size() < 2) {
            throw new IllegalArgumentException("An entry needs at least two lines");
        }
        long debits = 0;
        long credits = 0;
        for (Line line : lines) {
            if (line.amount() <= 0) {
                throw new IllegalArgumentException("Line amounts must be positive");
            }
            if (line.side() == Side.DEBIT) {
                debits = Math.addExact(debits, line.amount());
            } else {
                credits = Math.addExact(credits, line.amount());
            }
        }
        if (debits != credits) {
            throw new IllegalArgumentException("Debits " + debits + " and credits " + credits + " don't match");
        }
        Map<UUID, LedgerAccount> found = accounts.findAllById(lines.stream().map(Line::accountId).toList()).stream()
                .collect(Collectors.toMap(LedgerAccount::getId, Function.identity()));
        for (Line line : lines) {
            LedgerAccount account = found.get(line.accountId());
            if (account == null || account.getCurrency() != currency) {
                throw new IllegalArgumentException("Account " + line.accountId() + " isn't a " + currency + " account");
            }
        }
    }

    private JournalEntry entry(ResultSet rs, int row) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        List<PostedLine> lines = jdbc.query("""
                SELECT l.account_id, a.type, l.side, l.amount
                FROM journal_lines l JOIN ledger_accounts a ON a.id = l.account_id
                WHERE l.entry_id = ? ORDER BY l.line_number""",
                (l, n) -> new PostedLine(l.getObject("account_id", UUID.class), AccountType.valueOf(l.getString("type")),
                        Side.valueOf(l.getString("side")), l.getLong("amount")),
                id);
        return new JournalEntry(id, EntryKind.valueOf(rs.getString("kind")), rs.getObject("reference_id", UUID.class),
                CurrencyCode.valueOf(rs.getString("currency")), rs.getString("description"),
                rs.getTimestamp("created_at").toInstant(), lines);
    }
}
