package com.transactionhub.engine.payments;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.money.Money;
import java.util.UUID;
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

    @Transactional(readOnly = true)
    public PaymentIntent get(UUID merchantId, UUID paymentIntentId) {
        return paymentIntents.findByIdAndMerchantId(paymentIntentId, merchantId)
                .orElseThrow(() -> ApiException.notFound("payment intent", paymentIntentId.toString()));
    }
}
