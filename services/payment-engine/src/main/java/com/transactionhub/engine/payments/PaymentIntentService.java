package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.money.Money;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentIntentService {

    private final PaymentIntentRepository paymentIntents;

    PaymentIntentService(PaymentIntentRepository paymentIntents) {
        this.paymentIntents = paymentIntents;
    }

    @Transactional
    public PaymentIntent create(UUID merchantId, Money amount, String description) {
        return paymentIntents.save(new PaymentIntent(merchantId, amount, description));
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

    @Transactional(readOnly = true)
    public List<PaymentStatusChange> history(UUID merchantId, UUID paymentIntentId) {
        return List.copyOf(get(merchantId, paymentIntentId).getHistory());
    }

    @Transactional(readOnly = true)
    public PaymentIntent get(UUID merchantId, UUID paymentIntentId) {
        return paymentIntents.findByIdAndMerchantId(paymentIntentId, merchantId)
                .orElseThrow(() -> ApiException.notFound("payment intent", paymentIntentId.toString()));
    }
}
