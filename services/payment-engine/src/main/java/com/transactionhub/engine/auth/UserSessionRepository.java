package com.transactionhub.engine.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface UserSessionRepository extends JpaRepository<UserSession, String> {

    /** Suspending a merchant takes effect on its existing sessions immediately. */
    @Query("""
            SELECT s FROM UserSession s JOIN FETCH s.user u JOIN FETCH u.merchant m
            WHERE s.tokenHash = :tokenHash
              AND s.expiresAt > :now
              AND m.status = com.transactionhub.engine.merchants.MerchantStatus.ACTIVE
            """)
    Optional<UserSession> findActive(String tokenHash, Instant now);

    @Modifying
    @Query("DELETE FROM UserSession s WHERE s.tokenHash = :tokenHash")
    void deleteByTokenHash(String tokenHash);

    @Modifying
    @Query("DELETE FROM UserSession s WHERE s.user.id = :userId AND s.expiresAt <= :now")
    void deleteExpired(UUID userId, Instant now);
}
