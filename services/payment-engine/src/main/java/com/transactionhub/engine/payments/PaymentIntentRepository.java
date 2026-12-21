package com.transactionhub.engine.payments;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentIntentRepository extends JpaRepository<PaymentIntent, UUID> {

    /** Scoped to a merchant, so another merchant's payment is simply not found. */
    Optional<PaymentIntent> findByIdAndMerchantId(UUID id, UUID merchantId);

    // IDs are time-ordered, so sorting by ID lists the newest payments first.
    List<PaymentIntent> findByMerchantIdOrderByIdDesc(UUID merchantId, Limit limit);

    List<PaymentIntent> findByMerchantIdAndIdLessThanOrderByIdDesc(UUID merchantId, UUID startingAfter, Limit limit);
}
