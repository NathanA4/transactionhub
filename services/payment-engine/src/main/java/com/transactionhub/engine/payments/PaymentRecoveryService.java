package com.transactionhub.engine.payments;

import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.gateway.GatewayClient;
import com.transactionhub.engine.gateway.GatewayException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Finishes payments left in PROCESSING because the gateway timed out or was down during confirm. The gateway is
 * asked what it decided. If it never got the request, the request is sent again with the same reference, which the
 * gateway treats as a retry, so the customer is never charged twice.
 */
@Service
public class PaymentRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryService.class);

    private final PaymentIntentRepository paymentIntents;
    private final GatewayClient gateway;
    private final TransactionTemplate transaction;
    private final TransactionTemplate readOnly;
    private final Duration recoverAfter;
    private final Duration giveUpAfter;
    private final int batchSize;

    PaymentRecoveryService(PaymentIntentRepository paymentIntents, GatewayClient gateway,
            TransactionTemplate transaction,
            @Value("${transactionhub.payments.recover-after:30s}") Duration recoverAfter,
            @Value("${transactionhub.payments.recovery-give-up-after:1h}") Duration giveUpAfter,
            @Value("${transactionhub.payments.recovery-batch-size:50}") int batchSize) {
        this.paymentIntents = paymentIntents;
        this.gateway = gateway;
        this.transaction = transaction;
        this.readOnly = new TransactionTemplate(transaction.getTransactionManager());
        this.readOnly.setReadOnly(true);
        this.recoverAfter = recoverAfter;
        this.giveUpAfter = giveUpAfter;
        this.batchSize = batchSize;
    }

    public enum Outcome { RESOLVED, STILL_PROCESSING, GAVE_UP, SKIPPED }

    @Scheduled(fixedDelayString = "${transactionhub.payments.recovery-interval:1m}")
    void sweep() {
        List<Outcome> outcomes = recoverStuck(Instant.now());
        long resolved = outcomes.stream().filter(o -> o == Outcome.RESOLVED || o == Outcome.GAVE_UP).count();
        if (resolved > 0) {
            log.info("Recovered {} payment intents stuck in processing", resolved);
        }
    }

    /**
     * Only payments processing for longer than recover-after are touched. That is longer than the gateway read
     * timeout, so a confirm still waiting on its own answer is left alone.
     */
    public List<Outcome> recoverStuck(Instant now) {
        return paymentIntents.findIdsProcessingSince(now.minus(recoverAfter), Limit.of(batchSize)).stream()
                .map(id -> recover(id, now))
                .toList();
    }

    /** What the gateway call needs, read in a short transaction so none is held open during the call. */
    private record Stuck(Instant processingSince, long amount, String currency, String paymentMethod) {}

    Outcome recover(UUID id, Instant now) {
        Stuck payment = readOnly.execute(status -> paymentIntents.findById(id)
                .filter(p -> p.getStatus() == PaymentIntentStatus.PROCESSING)
                .map(p -> new Stuck(p.getStatusChangedAt(), p.getAmount().minorUnits(),
                        p.getAmount().currency().name(), p.getPaymentMethod()))
                .orElse(null));
        if (payment == null) {
            return Outcome.SKIPPED;
        }
        String reference = id.toString();
        try {
            // Look first: the gateway may well have decided while we stopped waiting.
            Optional<GatewayAuthorization> decided = gateway.find(reference);
            if (decided.isPresent()) {
                return finish(id, p -> p.applyAuthorization(decided.get()), Outcome.RESOLVED);
            }
            if (!now.isBefore(payment.processingSince().plus(giveUpAfter))) {
                log.warn("Payment intent {} gave up after {} with no gateway decision", id, giveUpAfter);
                return finish(id, p -> p.decline(DeclineCode.GENERIC_DECLINE), Outcome.GAVE_UP);
            }
            GatewayAuthorization retried = gateway.authorize(reference, payment.amount(), payment.currency(),
                    payment.paymentMethod());
            return finish(id, p -> p.applyAuthorization(retried), Outcome.RESOLVED);
        } catch (GatewayException ex) {
            if (ex.kind() == GatewayException.Kind.REJECTED) {
                return finish(id, p -> p.decline(DeclineCode.fromGateway(ex.code())), Outcome.RESOLVED);
            }
            log.debug("Payment intent {} still waiting on the gateway: {}", id, ex.kind());
            return Outcome.STILL_PROCESSING;
        }
    }

    private Outcome finish(UUID id, Consumer<PaymentIntent> change, Outcome outcome) {
        try {
            transaction.executeWithoutResult(status -> {
                PaymentIntent payment = paymentIntents.findById(id).orElseThrow();
                change.accept(payment);
                paymentIntents.saveAndFlush(payment);
            });
            return outcome;
        } catch (OptimisticLockingFailureException e) {
            // A confirm that finally got its answer, or another sweep, got there first.
            return Outcome.SKIPPED;
        } catch (DataAccessException e) {
            log.warn("Payment intent {} could not be recovered: {}", id, e.getMostSpecificCause().getMessage());
            return Outcome.SKIPPED;
        }
    }
}
