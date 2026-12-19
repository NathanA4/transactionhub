package com.transactionhub.engine.merchants;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.error.ErrorType;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository users;

    UserService(UserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<AuthenticatedUser> list(UUID merchantId) {
        return users.findAllByMerchantIdOrderByCreatedAt(merchantId).stream().map(AuthenticatedUser::from).toList();
    }

    /** Takes effect on the user's next request, even if they are already signed in. */
    @Transactional
    public AuthenticatedUser changeRole(UUID merchantId, UUID userId, UserRole role) {
        // Someone else's user looks exactly like one that does not exist.
        User user = users.findByIdAndMerchantId(userId, merchantId)
                .orElseThrow(() -> ApiException.notFound("user", userId.toString()));
        // A merchant always keeps exactly one owner, so it can never be locked out.
        if (user.getRole() == UserRole.OWNER) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorType.INVALID_REQUEST, "owner_role_fixed",
                    "The owner's role cannot be changed", "role");
        }
        if (role == UserRole.OWNER) {
            throw ApiException.invalid("role_not_assignable", "A merchant can only have one owner", "role");
        }
        user.changeRole(role);
        return AuthenticatedUser.from(user);
    }
}
