package com.transactionhub.engine.ledger;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.ledger.AccountType.Side;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record JournalEntry(UUID id, EntryKind kind, UUID referenceId, CurrencyCode currency, String description,
        Instant createdAt, List<PostedLine> lines) {

    /** What gets passed in when posting. */
    public record Line(UUID accountId, Side side, long amount) {

        public static Line debit(LedgerAccount account, long amount) {
            return new Line(account.getId(), Side.DEBIT, amount);
        }

        public static Line credit(LedgerAccount account, long amount) {
            return new Line(account.getId(), Side.CREDIT, amount);
        }
    }

    public record PostedLine(UUID accountId, AccountType accountType, Side side, long amount) {}
}
