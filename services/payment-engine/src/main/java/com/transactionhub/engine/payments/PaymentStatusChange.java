package com.transactionhub.engine.payments;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.UuidGenerator;

/** One step in a payment's history. Never changed once written, and the database enforces that too. */
@Entity
@Immutable
@Table(name = "payment_status_changes")
public class PaymentStatusChange {

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_intent_id", nullable = false, updatable = false)
    private PaymentIntent paymentIntent;

    @Column(nullable = false, updatable = false)
    private int sequence;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 30)
    private PaymentIntentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 30)
    private PaymentIntentStatus toStatus;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    protected PaymentStatusChange() {}

    PaymentStatusChange(PaymentIntent paymentIntent, int sequence, PaymentIntentStatus fromStatus,
            PaymentIntentStatus toStatus, Instant changedAt) {
        this.paymentIntent = paymentIntent;
        this.sequence = sequence;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.changedAt = changedAt;
    }

    public int getSequence() {
        return sequence;
    }

    /** Empty for the first entry, when the payment was created. */
    public PaymentIntentStatus getFromStatus() {
        return fromStatus;
    }

    public PaymentIntentStatus getToStatus() {
        return toStatus;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
