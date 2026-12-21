package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.common.web.CurrencyParameter;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import com.transactionhub.engine.merchants.MerchantService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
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
    record CreateRequest(@NotNull @Positive Long amount, String currency, @Size(max = 500) String description) {}

    record PaymentIntentResponse(UUID id, long amount, CurrencyCode currency, PaymentIntentStatus status,
            String description, Instant createdAt) {

        static PaymentIntentResponse from(PaymentIntent payment) {
            return new PaymentIntentResponse(payment.getId(), payment.getAmount().minorUnits(),
                    payment.getAmount().currency(), payment.getStatus(), payment.getDescription(),
                    payment.getCreatedAt());
        }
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
                user.merchantId(), new Money(request.amount(), currency), request.description()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PAYMENTS_READ')")
    PaymentIntentResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return PaymentIntentResponse.from(paymentIntents.get(user.merchantId(), id));
    }
}
