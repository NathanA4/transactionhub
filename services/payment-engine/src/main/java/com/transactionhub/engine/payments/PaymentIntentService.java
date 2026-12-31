package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.error.ErrorType;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.gateway.GatewayClient;
import com.transactionhub.engine.gateway.GatewayException;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PaymentIntentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentIntentService.class);

    /** Test card tokens only. Anything shaped like a card number is refused before it leaves this service. */
    private static final Pattern TEST_TOKEN = Pattern.compile("^tok_[a-z0-9_]{1,36}$");

    private final PaymentIntentRepository paymentIntents;
    private final GatewayClient gateway;
    private final TransactionTemplate transaction;
    private final PaymentUpdates updates;
    private final CaptureBookings bookings;

    PaymentIntentService(PaymentIntentRepository paymentIntents, GatewayClient gateway,
            TransactionTemplate transaction, PaymentUpdates updates, CaptureBookings bookings) {
        this.paymentIntents = paymentIntents;
        this.gateway = gateway;
        this.transaction = transaction;
        this.updates = updates;
        this.bookings = bookings;
    }

    @Transactional
    public PaymentIntent create(UUID merchantId, Money amount, String description) {
        return create(merchantId, amount, description, CaptureMethod.AUTOMATIC);
    }

    @Transactional
    public PaymentIntent create(UUID merchantId, Money amount, String description, CaptureMethod captureMethod) {
        return paymentIntents.save(new PaymentIntent(merchantId, amount, description, captureMethod));
    }

    /**
     * Sends the payment to the gateway. The payment is marked PROCESSING and saved before the call, so a second
     * confirm of the same payment gets a 409 instead of a second authorization. No database transaction is held
     * open while waiting on the gateway. If the gateway times out or is down the payment stays PROCESSING, since
     * the gateway may still have decided.
     */
    public PaymentIntent confirm(UUID merchantId, UUID paymentIntentId, String paymentMethod) {
        if (paymentMethod == null || !TEST_TOKEN.matcher(paymentMethod).matches()) {
            throw ApiException.invalid("parameter_invalid",
                    "payment_method must be a test card token such as tok_visa. Card numbers are never accepted.",
                    "payment_method");
        }
        PaymentIntent started = transaction.execute(status -> {
            PaymentIntent payment = getForUpdate(merchantId, paymentIntentId);
            payment.startConfirmation(paymentMethod);
            return paymentIntents.saveAndFlush(payment);
        });

        GatewayAuthorization authorization;
        try {
            authorization = gateway.authorize(started.getId().toString(), started.getAmount().minorUnits(),
                    started.getAmount().currency().name(), paymentMethod);
        } catch (GatewayException ex) {
            if (ex.kind() == GatewayException.Kind.REJECTED) {
                // The gateway refused the request itself. To the merchant that is still a declined payment.
                DeclineCode code = DeclineCode.fromGateway(ex.code());
                log.info("Payment intent {} declined, gateway rejected it with {}", paymentIntentId, ex.code());
                return updates.update(paymentIntentId, payment -> payment.decline(code));
            }
            throw ex.kind() == GatewayException.Kind.TIMEOUT
                    ? new ApiException(HttpStatus.GATEWAY_TIMEOUT, ErrorType.API, "gateway_timeout",
                            "The gateway did not answer in time. The payment is still processing.", null)
                    : new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorType.API, "gateway_unavailable",
                            "The gateway could not be reached. The payment is still processing.", null);
        }
        PaymentIntent finished = updates.update(paymentIntentId, payment -> payment.applyAuthorization(authorization));
        if (finished.getDeclineCode() != null) {
            // The card token is never logged, only what the gateway said.
            log.info("Payment intent {} declined by the gateway with {}", paymentIntentId, authorization.declineCode());
        }
        return finished;
    }

    public record Page(List<PaymentIntent> data, boolean hasMore) {}

    /** Newest first. Pass the last ID of one page as startingAfter to get the next page. */
    @Transactional(readOnly = true)
    public Page list(UUID merchantId, int limit, UUID startingAfter) {
        // One extra row tells us whether another page exists.
        Limit fetch = Limit.of(limit + 1);
        List<PaymentIntent> rows = startingAfter == null
                ? paymentIntents.findByMerchantIdOrderByIdDesc(merchantId, fetch)
                : paymentIntents.findByMerchantIdAndIdLessThanOrderByIdDesc(merchantId, startingAfter, fetch);
        boolean hasMore = rows.size() > limit;
        return new Page(hasMore ? rows.subList(0, limit) : rows, hasMore);
    }

    /**
     * The version check turns a cancel that races another change into a 409 instead of a lost update. Flushing
     * here makes that happen inside this call, not after the response has been sent.
     */
    @Transactional
    public PaymentIntent cancel(UUID merchantId, UUID paymentIntentId, CancellationReason reason) {
        PaymentIntent payment = getForUpdate(merchantId, paymentIntentId);
        payment.cancel(reason);
        return paymentIntents.saveAndFlush(payment);
    }

    /** Same as cancel: the version check makes a capture that races the expiry job or a cancel a clean 409. */
    @Transactional
    public PaymentIntent capture(UUID merchantId, UUID paymentIntentId, Long amountToCapture) {
        PaymentIntent payment = getForUpdate(merchantId, paymentIntentId);
        payment.capture(amountToCapture);
        PaymentIntent saved = paymentIntents.saveAndFlush(payment);
        bookings.bookIfCaptured(saved);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<PaymentStatusChange> history(UUID merchantId, UUID paymentIntentId) {
        return List.copyOf(get(merchantId, paymentIntentId).getHistory());
    }

    private PaymentIntent getForUpdate(UUID merchantId, UUID paymentIntentId) {
        return paymentIntents.lockByIdAndMerchantId(paymentIntentId, merchantId)
                .orElseThrow(() -> ApiException.notFound("payment intent", paymentIntentId.toString()));
    }

    @Transactional(readOnly = true)
    public PaymentIntent get(UUID merchantId, UUID paymentIntentId) {
        return paymentIntents.findByIdAndMerchantId(paymentIntentId, merchantId)
                .orElseThrow(() -> ApiException.notFound("payment intent", paymentIntentId.toString()));
    }
}
