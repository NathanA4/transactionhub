package com.transactionhub.engine.payments;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Moves payments past their deadline to EXPIRED. */
@Service
public class PaymentExpiryService {

    private static final Logger log = LoggerFactory.getLogger(PaymentExpiryService.class);

    private final PaymentIntentRepository paymentIntents;
    private final TransactionTemplate transaction;
    private final int batchSize;

    PaymentExpiryService(PaymentIntentRepository paymentIntents, TransactionTemplate transaction,
            @Value("${transactionhub.payments.expiry-batch-size:100}") int batchSize) {
        this.paymentIntents = paymentIntents;
        this.transaction = transaction;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${transactionhub.payments.expiry-sweep-interval:1m}")
    void sweep() {
        int expired = expireDue(Instant.now());
        if (expired > 0) {
            log.info("Expired {} payment intents", expired);
        }
    }

    /**
     * Each payment gets its own transaction, so one that was canceled or changed at the same moment is skipped
     * without undoing the rest. Anything left over is picked up by the next sweep.
     */
    public int expireDue(Instant now) {
        List<UUID> due = paymentIntents.findIdsDueForExpiry(now, Limit.of(batchSize));
        int expired = 0;
        for (UUID id : due) {
            try {
                Boolean done = transaction.execute(status -> {
                    PaymentIntent payment = paymentIntents.findById(id).orElse(null);
                    if (payment == null || !payment.isDueForExpiry(now)) {
                        return false;
                    }
                    payment.expire(now);
                    paymentIntents.saveAndFlush(payment);
                    return true;
                });
                if (Boolean.TRUE.equals(done)) {
                    expired++;
                }
            } catch (OptimisticLockingFailureException e) {
                log.debug("Payment intent {} changed while expiring, skipped", id);
            } catch (DataAccessException e) {
                // don't let one bad row block everyone else in the batch
                log.warn("Payment intent {} could not be expired: {}", id, e.getMostSpecificCause().getMessage());
            }
        }
        return expired;
    }
}
