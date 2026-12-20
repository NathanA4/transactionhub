package com.transactionhub.engine.payments;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentIntentRepository extends JpaRepository<PaymentIntent, UUID> {

    /** Scoped to a merchant, so another merchant's payment is simply not found. */
    Optional<PaymentIntent> findByIdAndMerchantId(UUID id, UUID merchantId);
}
