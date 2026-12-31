package com.transactionhub.engine.payments;

import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class PaymentUpdates {

    private final PaymentIntentRepository paymentIntents;
    private final TransactionTemplate transaction;
    private final CaptureBookings bookings;

    PaymentUpdates(PaymentIntentRepository paymentIntents, TransactionTemplate transaction,
            CaptureBookings bookings) {
        this.paymentIntents = paymentIntents;
        this.transaction = transaction;
        this.bookings = bookings;
    }

    // flush inside so a version clash fails here, not after
    PaymentIntent update(UUID id, Consumer<PaymentIntent> change) {
        return transaction.execute(status -> {
            PaymentIntent payment = paymentIntents.lockById(id).orElseThrow();
            change.accept(payment);
            PaymentIntent saved = paymentIntents.saveAndFlush(payment);
            bookings.bookIfCaptured(saved);
            return saved;
        });
    }
}
