package com.transactionhub.engine.payments;

import com.transactionhub.engine.merchants.AuthenticatedUser;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/payment-intents/{id}/refunds")
class RefundController {

    private final RefundService refunds;

    RefundController(RefundService refunds) {
        this.refunds = refunds;
    }

    record RefundRequest(Long amount, RefundReason reason) {}

    record RefundResponse(UUID id, UUID paymentIntentId, long amount, RefundReason reason, Instant createdAt) {

        static RefundResponse from(Refund refund) {
            return new RefundResponse(refund.getId(), refund.getPaymentIntentId(), refund.getAmount(),
                    refund.getReason(), refund.getCreatedAt());
        }
    }

    record RefundList(List<RefundResponse> data) {}

    /** The body is optional: leave it out to refund everything that's left. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PAYMENTS_REFUND')")
    RefundResponse create(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
            @RequestBody(required = false) RefundRequest request) {
        Long amount = request == null ? null : request.amount();
        RefundReason reason = request == null ? null : request.reason();
        return RefundResponse.from(refunds.refund(user.merchantId(), id, amount, reason));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PAYMENTS_READ')")
    RefundList list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return new RefundList(refunds.list(user.merchantId(), id).stream().map(RefundResponse::from).toList());
    }
}
