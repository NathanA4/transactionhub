package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.money.CurrencyCode;
import java.time.Instant;
import java.util.UUID;

record PaymentIntentResponse(UUID id, long amount, CurrencyCode currency, PaymentIntentStatus status,
        String description, CaptureMethod captureMethod, long amountCapturable, String paymentMethod,
        Long amountCaptured, Instant capturedAt, Long fee, long amountRefunded, String gatewayAuthorizationId,
        Decline decline, Instant expiresAt, CancellationReason cancellationReason, Instant canceledAt,
        Instant createdAt) {

    static PaymentIntentResponse from(PaymentIntent payment) {
        return new PaymentIntentResponse(payment.getId(), payment.getAmount().minorUnits(),
                payment.getAmount().currency(), payment.getStatus(), payment.getDescription(),
                payment.getCaptureMethod(), payment.getAmountCapturable(), payment.getPaymentMethod(),
                payment.getAmountCaptured(), payment.getCapturedAt(), payment.getFee(), payment.getAmountRefunded(),
                payment.getGatewayAuthorizationId(), Decline.from(payment.getDeclineCode()), payment.getExpiresAt(),
                payment.getCancellationReason(), payment.getCanceledAt(), payment.getCreatedAt());
    }

    /** Only present on a declined payment. The message is safe to show the customer. */
    record Decline(DeclineCode code, String message, boolean customerCanRetry) {

        static Decline from(DeclineCode code) {
            return code == null ? null : new Decline(code, code.message(), code.customerCanRetry());
        }
    }
}
