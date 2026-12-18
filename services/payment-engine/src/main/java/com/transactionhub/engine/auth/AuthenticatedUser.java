package com.transactionhub.engine.auth;

import com.transactionhub.engine.merchants.User;
import com.transactionhub.engine.merchants.UserRole;
import java.util.UUID;

/** The signed-in user. Controllers must take the merchant ID from here, never from the request. */
public record AuthenticatedUser(UUID id, UUID merchantId, String email, String fullName, UserRole role) {

    static AuthenticatedUser from(User user) {
        return new AuthenticatedUser(
                user.getId(), user.getMerchant().getId(), user.getEmail(), user.getFullName(), user.getRole());
    }
}
