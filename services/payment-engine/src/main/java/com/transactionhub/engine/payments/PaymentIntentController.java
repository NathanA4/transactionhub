package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.common.web.CurrencyParameter;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import com.transactionhub.engine.merchants.MerchantService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/payment-intents")
class PaymentIntentController {

    private final PaymentIntentService paymentIntents;
    private final MerchantService merchants;

    PaymentIntentController(PaymentIntentService paymentIntents, MerchantService merchants) {
        this.paymentIntents = paymentIntents;
        this.merchants = merchants;
    }

    /** The amount is in the currency's smallest unit. The currency defaults to the merchant's own. */
    record CreateRequest(@NotNull @Positive @Max(PaymentIntent.MAX_AMOUNT) Long amount, String currency,
            @Size(max = 500) String description, CaptureMethod captureMethod) {}

    record PaymentIntentResponse(UUID id, long amount, CurrencyCode currency, PaymentIntentStatus status,
            String description, CaptureMethod captureMethod, long amountCapturable, String paymentMethod,
            Long amountCaptured, Instant capturedAt, String gatewayAuthorizationId, Decline decline,
            Instant expiresAt, CancellationReason cancellationReason, Instant canceledAt, Instant createdAt) {

        static PaymentIntentResponse from(PaymentIntent payment) {
            return new PaymentIntentResponse(payment.getId(), payment.getAmount().minorUnits(),
                    payment.getAmount().currency(), payment.getStatus(), payment.getDescription(),
                    payment.getCaptureMethod(), payment.getAmountCapturable(), payment.getPaymentMethod(),
                    payment.getAmountCaptured(), payment.getCapturedAt(), payment.getGatewayAuthorizationId(),
                    Decline.from(payment.getDeclineCode()), payment.getExpiresAt(), payment.getCancellationReason(),
                    payment.getCanceledAt(), payment.getCreatedAt());
        }
    }

    /** Only present on a declined payment. The message is safe to show the customer. */
    record Decline(DeclineCode code, String message, boolean customerCanRetry) {

        static Decline from(DeclineCode code) {
            return code == null ? null : new Decline(code, code.message(), code.customerCanRetry());
        }
    }

    record PaymentIntentList(List<PaymentIntentResponse> data, boolean hasMore) {}

    private static final int MAX_PAGE_SIZE = 100;

    @GetMapping
    @PreAuthorize("hasAuthority('PAYMENTS_READ')")
    PaymentIntentList list(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(name = "starting_after", required = false) UUID startingAfter) {
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw ApiException.invalid("parameter_invalid", "limit must be between 1 and " + MAX_PAGE_SIZE, "limit");
        }
        PaymentIntentService.Page page = paymentIntents.list(user.merchantId(), limit, startingAfter);
        return new PaymentIntentList(page.data().stream().map(PaymentIntentResponse::from).toList(), page.hasMore());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PAYMENTS_CREATE')")
    PaymentIntentResponse create(
            @AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody CreateRequest request) {
        CurrencyCode currency = request.currency() == null
                ? merchants.get(user.merchantId()).getDefaultCurrency()
                : CurrencyParameter.parse(request.currency(), "currency");
        return PaymentIntentResponse.from(paymentIntents.create(
                user.merchantId(), new Money(request.amount(), currency), request.description(),
                request.captureMethod() == null ? CaptureMethod.AUTOMATIC : request.captureMethod()));
    }

    record ConfirmRequest(String paymentMethod) {}

    /** Authorizes the payment with a test card token, for example {"payment_method": "tok_visa"}. */
    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('PAYMENTS_CREATE')")
    PaymentIntentResponse confirm(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
            @RequestBody ConfirmRequest request) {
        return PaymentIntentResponse.from(paymentIntents.confirm(user.merchantId(), id, request.paymentMethod()));
    }

    record CaptureRequest(Long amountToCapture) {}

    /** Collects a MANUAL payment the gateway approved. The body is optional: leave it out to capture everything. */
    @PostMapping("/{id}/capture")
    @PreAuthorize("hasAuthority('PAYMENTS_CAPTURE')")
    PaymentIntentResponse capture(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
            @RequestBody(required = false) CaptureRequest request) {
        Long amount = request == null ? null : request.amountToCapture();
        return PaymentIntentResponse.from(paymentIntents.capture(user.merchantId(), id, amount));
    }

    record CancelRequest(CancellationReason cancellationReason) {}

    /** The body is optional. Send {"cancellation_reason": "DUPLICATE"} to record why. */
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('PAYMENTS_CANCEL')")
    PaymentIntentResponse cancel(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
            @RequestBody(required = false) CancelRequest request) {
        CancellationReason reason = request == null ? null : request.cancellationReason();
        return PaymentIntentResponse.from(paymentIntents.cancel(user.merchantId(), id, reason));
    }

    record StatusChangeResponse(int sequence, PaymentIntentStatus fromStatus, PaymentIntentStatus toStatus,
            Instant changedAt) {}

    record StatusHistory(List<StatusChangeResponse> data) {}

    /** Every status the payment has had, oldest first. */
    @GetMapping("/{id}/history")
    @PreAuthorize("hasAuthority('PAYMENTS_READ')")
    StatusHistory history(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return new StatusHistory(paymentIntents.history(user.merchantId(), id).stream()
                .map(change -> new StatusChangeResponse(change.getSequence(), change.getFromStatus(),
                        change.getToStatus(), change.getChangedAt()))
                .toList());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PAYMENTS_READ')")
    PaymentIntentResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return PaymentIntentResponse.from(paymentIntents.get(user.merchantId(), id));
    }
}
