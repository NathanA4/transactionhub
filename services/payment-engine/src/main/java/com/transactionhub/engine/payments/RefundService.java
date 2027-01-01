package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.ledger.AccountType;
import com.transactionhub.engine.ledger.EntryKind;
import com.transactionhub.engine.ledger.Journal;
import com.transactionhub.engine.ledger.JournalEntry.Line;
import com.transactionhub.engine.ledger.LedgerAccounts;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefundService {

    private final PaymentIntentRepository paymentIntents;
    private final RefundRepository refunds;
    private final Journal journal;
    private final LedgerAccounts accounts;

    RefundService(PaymentIntentRepository paymentIntents, RefundRepository refunds, Journal journal,
            LedgerAccounts accounts) {
        this.paymentIntents = paymentIntents;
        this.refunds = refunds;
        this.journal = journal;
        this.accounts = accounts;
    }

    /** Leave the amount out to refund whatever is left. The platform keeps its fee either way. */
    @Transactional
    public Refund refund(UUID merchantId, UUID paymentIntentId, Long amount, RefundReason reason) {
        // locked, so two refunds at once can't both see the same amount left
        PaymentIntent payment = paymentIntents.lockByIdAndMerchantId(paymentIntentId, merchantId)
                .orElseThrow(() -> notFound(paymentIntentId));
        long refunded = payment.refund(amount);
        paymentIntents.saveAndFlush(payment);
        Refund refund = refunds.saveAndFlush(new Refund(paymentIntentId, refunded, reason));

        CurrencyCode currency = payment.getAmount().currency();
        journal.post(EntryKind.REFUND, refund.getId(), currency, "Refunded payment", List.of(
                Line.debit(accounts.merchantAccount(merchantId, AccountType.MERCHANT_PENDING, currency), refunded),
                Line.credit(accounts.platformAccount(AccountType.GATEWAY_CLEARING, currency), refunded)));
        return refund;
    }

    /** Newest first. */
    @Transactional(readOnly = true)
    public List<Refund> list(UUID merchantId, UUID paymentIntentId) {
        paymentIntents.findByIdAndMerchantId(paymentIntentId, merchantId)
                .orElseThrow(() -> notFound(paymentIntentId));
        return refunds.findByPaymentIntentIdOrderByIdDesc(paymentIntentId);
    }

    private static ApiException notFound(UUID paymentIntentId) {
        return ApiException.notFound("payment intent", paymentIntentId.toString());
    }
}
