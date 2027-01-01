package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.error.ErrorType;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.http.HttpStatus;

/** One payment a merchant wants to collect. The amount and currency never change after creation. */
@Entity
@Table(name = "payment_intents")
public class PaymentIntent {

    /** 999,999.99 in a two-decimal currency. Matches the payment_intents_amount_max constraint. */
    public static final long MAX_AMOUNT = 99_999_999;

    /** How long a new payment waits to be confirmed. */
    public static final Duration CONFIRMATION_WINDOW = Duration.ofHours(24);

    /** How long an approved payment waits to be captured. */
    public static final Duration CAPTURE_WINDOW = Duration.ofDays(7);

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PaymentIntentStatus status;

    @Column(length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "capture_method", nullable = false, updatable = false, length = 10)
    private CaptureMethod captureMethod;

    @Column(name = "payment_method", length = 40)
    private String paymentMethod;

    @Column(name = "gateway_authorization_id", length = 100)
    private String gatewayAuthorizationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decline_code", length = 50)
    private DeclineCode declineCode;

    @Column(name = "amount_captured")
    private Long amountCaptured;

    @Column(name = "captured_at")
    private Instant capturedAt;

    @Column
    private Long fee;

    @Column(name = "amount_refunded", nullable = false)
    private long amountRefunded;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // Only set while the payment is waiting on the merchant. Cleared when it moves on.
    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "canceled_at")
    private Instant canceledAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancellation_reason", length = 30)
    private CancellationReason cancellationReason;

    @Version
    @Column(nullable = false)
    private long version;

    // Saved together with the payment, so a status change is never stored without its history entry.
    @OneToMany(mappedBy = "paymentIntent", cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    @OrderBy("sequence")
    private List<PaymentStatusChange> history = new ArrayList<>();

    protected PaymentIntent() {}

    public PaymentIntent(UUID merchantId, Money amount, String description) {
        this(merchantId, amount, description, CaptureMethod.AUTOMATIC);
    }

    public PaymentIntent(UUID merchantId, Money amount, String description, CaptureMethod captureMethod) {
        if (!amount.isPositive() || amount.minorUnits() > MAX_AMOUNT) {
            throw new IllegalArgumentException("Payment amount must be between 1 and " + MAX_AMOUNT + ": " + amount);
        }
        this.merchantId = Objects.requireNonNull(merchantId, "merchantId");
        this.amount = amount.minorUnits();
        this.currency = amount.currency();
        this.status = PaymentIntentStatus.REQUIRES_CONFIRMATION;
        this.captureMethod = Objects.requireNonNull(captureMethod, "captureMethod");
        this.description = description == null || description.isBlank() ? null : description.strip();
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        this.expiresAt = createdAt.plus(CONFIRMATION_WINDOW);
        record(null, status, createdAt);
    }

    /**
     * Moves the payment to its next status. A move the state machine does not allow is a conflict, because the
     * payment is in the wrong status for what was asked. The version column makes two requests that both read
     * the old status unable to both apply their move.
     */
    public void transitionTo(PaymentIntentStatus next) {
        if (!status.canMoveTo(next)) {
            throw unexpectedState("This payment is " + status + " and cannot become " + next);
        }
        PaymentIntentStatus previous = status;
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        status = next;
        expiresAt = next == PaymentIntentStatus.REQUIRES_CAPTURE ? now.plus(CAPTURE_WINDOW) : null;
        if (next == PaymentIntentStatus.SUCCEEDED) {
            // The whole amount unless a partial capture says otherwise.
            amountCaptured = amount;
            capturedAt = now;
        }
        record(previous, next, now);
    }

    /** Only a payment that has not been collected yet can be canceled. The state machine decides which. */
    public void cancel(CancellationReason reason) {
        transitionTo(PaymentIntentStatus.CANCELED);
        canceledAt = history.get(history.size() - 1).getChangedAt();
        cancellationReason = reason;
    }

    /** Step one of confirming: the payment is about to go to the gateway with this test card token. */
    public void startConfirmation(String paymentMethod) {
        transitionTo(PaymentIntentStatus.PROCESSING);
        this.paymentMethod = Objects.requireNonNull(paymentMethod, "paymentMethod");
    }

    /** Step two: the gateway decided. An approval is held or collected depending on the capture method. */
    public void applyAuthorization(GatewayAuthorization authorization) {
        gatewayAuthorizationId = authorization.id();
        if (!authorization.approved()) {
            decline(DeclineCode.fromGateway(authorization.declineCode()));
        } else if (captureMethod == CaptureMethod.MANUAL) {
            transitionTo(PaymentIntentStatus.REQUIRES_CAPTURE);
        } else {
            succeed(amount);
        }
    }

    /**
     * Collects a held payment. Leave the amount out to take all of it. A smaller amount takes only that much and
     * the rest is released: there is no second capture, the same way card gateways work.
     */
    public void capture(Long amountToCapture) {
        // PROCESSING may also move to SUCCEEDED, but only the gateway's answer does that, never a capture.
        if (status != PaymentIntentStatus.REQUIRES_CAPTURE) {
            throw unexpectedState("This payment is " + status + " and cannot be captured");
        }
        long toCapture = amountToCapture == null ? amount : amountToCapture;
        if (toCapture < 1 || toCapture > amount) {
            throw ApiException.invalid("parameter_invalid",
                    "amount_to_capture must be between 1 and " + amount, "amount_to_capture");
        }
        succeed(toCapture);
    }

    private void succeed(long captured) {
        transitionTo(PaymentIntentStatus.SUCCEEDED);
        amountCaptured = captured;
    }

    /** Gives back part of a captured payment, or all that's left when there's no amount. Returns how much. */
    long refund(Long requested) {
        if (status != PaymentIntentStatus.SUCCEEDED) {
            throw unexpectedState("This payment is " + status + " and cannot be refunded");
        }
        long left = amountCaptured - amountRefunded;
        if (left == 0) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorType.INVALID_REQUEST, "payment_already_refunded",
                    "This payment has already been fully refunded", null);
        }
        long toRefund = requested == null ? left : requested;
        if (toRefund < 1 || toRefund > left) {
            throw ApiException.invalid("parameter_invalid", "amount must be between 1 and " + left, "amount");
        }
        amountRefunded += toRefund;
        return toRefund;
    }

    private static ApiException unexpectedState(String message) {
        return new ApiException(HttpStatus.CONFLICT, ErrorType.INVALID_REQUEST, "payment_intent_unexpected_state",
                message, null);
    }

    public void decline(DeclineCode code) {
        transitionTo(PaymentIntentStatus.DECLINED);
        declineCode = Objects.requireNonNull(code, "code");
    }

    /** What could still be collected. Only an approved, uncaptured payment has anything to capture. */
    public long getAmountCapturable() {
        return status == PaymentIntentStatus.REQUIRES_CAPTURE ? amount : 0;
    }

    public boolean isDueForExpiry(Instant now) {
        return expiresAt != null && !now.isBefore(expiresAt);
    }

    public void expire(Instant now) {
        if (!isDueForExpiry(now)) {
            throw new IllegalStateException("Payment intent " + id + " is not due to expire yet");
        }
        transitionTo(PaymentIntentStatus.EXPIRED);
    }

    private void record(PaymentIntentStatus from, PaymentIntentStatus to, Instant at) {
        history.add(new PaymentStatusChange(this, history.size() + 1, from, to, at));
    }

    /** When the payment moved into its current status. */
    public Instant getStatusChangedAt() {
        return history.get(history.size() - 1).getChangedAt();
    }

    /** Oldest first, starting with the creation. */
    public List<PaymentStatusChange> getHistory() {
        return Collections.unmodifiableList(history);
    }

    public UUID getId() {
        return id;
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public Money getAmount() {
        return new Money(amount, currency);
    }

    public PaymentIntentStatus getStatus() {
        return status;
    }

    public String getDescription() {
        return description;
    }

    public CaptureMethod getCaptureMethod() {
        return captureMethod;
    }

    public String getPaymentMethod() {
        return paymentMethod;
    }

    public String getGatewayAuthorizationId() {
        return gatewayAuthorizationId;
    }

    /** Null until the payment succeeds. */
    public Long getAmountCaptured() {
        return amountCaptured;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }

    public Long getFee() {
        return fee;
    }

    public long getAmountRefunded() {
        return amountRefunded;
    }

    void chargeFee(long amount) {
        fee = amount;
    }

    /** Null unless the payment was declined. */
    public DeclineCode getDeclineCode() {
        return declineCode;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCanceledAt() {
        return canceledAt;
    }

    public CancellationReason getCancellationReason() {
        return cancellationReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
