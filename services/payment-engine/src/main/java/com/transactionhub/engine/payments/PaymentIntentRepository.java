package com.transactionhub.engine.payments;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PaymentIntentRepository extends JpaRepository<PaymentIntent, UUID> {

    /** Scoped to a merchant, so another merchant's payment is simply not found. */
    Optional<PaymentIntent> findByIdAndMerchantId(UUID id, UUID merchantId);

    // row lock before a change, so a second request waits and then sees the new status instead of
    // both writing the same history entry
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentIntent p where p.id = :id and p.merchantId = :merchantId")
    Optional<PaymentIntent> lockByIdAndMerchantId(UUID id, UUID merchantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentIntent p where p.id = :id")
    Optional<PaymentIntent> lockById(UUID id);

    // IDs are time-ordered, so sorting by ID lists the newest payments first.
    List<PaymentIntent> findByMerchantIdOrderByIdDesc(UUID merchantId, Limit limit);

    List<PaymentIntent> findByMerchantIdAndIdLessThanOrderByIdDesc(UUID merchantId, UUID startingAfter, Limit limit);

    // Oldest deadline first, so a backlog clears in order.
    @Query("select p.id from PaymentIntent p where p.expiresAt <= :now order by p.expiresAt")
    List<UUID> findIdsDueForExpiry(Instant now, Limit limit);

    // The last history entry of a PROCESSING payment is the move into PROCESSING, so its time is when it started.
    @Query("""
            select p.id from PaymentIntent p join p.history h
            where p.status = com.transactionhub.engine.payments.PaymentIntentStatus.PROCESSING
              and h.toStatus = com.transactionhub.engine.payments.PaymentIntentStatus.PROCESSING
              and h.changedAt <= :startedBefore
            order by h.changedAt
            """)
    List<UUID> findIdsProcessingSince(Instant startedBefore, Limit limit);
}
