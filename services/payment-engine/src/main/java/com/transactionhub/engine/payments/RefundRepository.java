package com.transactionhub.engine.payments;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RefundRepository extends JpaRepository<Refund, UUID> {

    List<Refund> findByPaymentIntentIdOrderByIdDesc(UUID paymentIntentId);
}
