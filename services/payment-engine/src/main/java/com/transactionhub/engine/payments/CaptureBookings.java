package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.fees.FeeSchedule;
import com.transactionhub.engine.ledger.AccountType;
import com.transactionhub.engine.ledger.EntryKind;
import com.transactionhub.engine.ledger.Journal;
import com.transactionhub.engine.ledger.JournalEntry.Line;
import com.transactionhub.engine.ledger.LedgerAccount;
import com.transactionhub.engine.ledger.LedgerAccounts;
import java.util.List;
import org.springframework.stereotype.Component;

// runs in the same transaction as the capture, so a payment is never captured without being booked
@Component
class CaptureBookings {

    private final Journal journal;
    private final LedgerAccounts accounts;
    private final FeeSchedule fees;

    CaptureBookings(Journal journal, LedgerAccounts accounts, FeeSchedule fees) {
        this.journal = journal;
        this.accounts = accounts;
        this.fees = fees;
    }

    void bookIfCaptured(PaymentIntent payment) {
        if (payment.getStatus() != PaymentIntentStatus.SUCCEEDED || payment.getAmountCaptured() == null) {
            return;
        }
        CurrencyCode currency = payment.getAmount().currency();
        long amount = payment.getAmountCaptured();
        if (payment.getFee() == null) {
            payment.chargeFee(fees.feeFor(new Money(amount, currency)).minorUnits());
        }
        LedgerAccount pending =
                accounts.merchantAccount(payment.getMerchantId(), AccountType.MERCHANT_PENDING, currency);
        journal.post(EntryKind.PAYMENT_CAPTURE, payment.getId(), currency, "Captured payment", List.of(
                Line.debit(accounts.platformAccount(AccountType.GATEWAY_CLEARING, currency), amount),
                Line.credit(pending, amount)));
        // the ledger doesn't take zero amounts
        if (payment.getFee() > 0) {
            journal.post(EntryKind.PLATFORM_FEE, payment.getId(), currency, "Platform fee", List.of(
                    Line.debit(pending, payment.getFee()),
                    Line.credit(accounts.platformAccount(AccountType.PLATFORM_FEES, currency), payment.getFee())));
        }
    }
}
