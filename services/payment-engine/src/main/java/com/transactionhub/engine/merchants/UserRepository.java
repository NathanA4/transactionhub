package com.transactionhub.engine.merchants;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, UUID> {

    /** Expects an email already passed through {@link User#normalizeEmail}. */
    Optional<User> findByEmail(String email);

    /** Scoped to a merchant, so a user ID from another tenant is simply not found. */
    Optional<User> findByIdAndMerchantId(UUID id, UUID merchantId);

    List<User> findAllByMerchantIdOrderByCreatedAt(UUID merchantId);
}
