package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.ledger.AccountType;
import com.transactionhub.engine.ledger.EntryKind;
import com.transactionhub.engine.ledger.Journal;
import com.transactionhub.engine.ledger.JournalEntry.Line;
import com.transactionhub.engine.ledger.LedgerAccounts;
import java.util.List;
import org.springframework.stereotype.Component;

// runs in the same transaction as the capture, so a payment is never captured without being booked
@Component
class CaptureBookings {

    private final Journal journal;
    private final LedgerAccounts accounts;

    CaptureBookings(Journal journal, LedgerAccounts accounts) {
        this.journal = journal;
        this.accounts = accounts;
    }

    void bookIfCaptured(PaymentIntent payment) {
        if (payment.getStatus() != PaymentIntentStatus.SUCCEEDED || payment.getAmountCaptured() == null) {
            return;
        }
        CurrencyCode currency = payment.getAmount().currency();
        long amount = payment.getAmountCaptured();
        journal.post(EntryKind.PAYMENT_CAPTURE, payment.getId(), currency, "Captured payment", List.of(
                Line.debit(accounts.platformAccount(AccountType.GATEWAY_CLEARING, currency), amount),
                Line.credit(accounts.merchantAccount(payment.getMerchantId(), AccountType.MERCHANT_PENDING, currency),
                        amount)));
    }
}
