package com.transactionhub.engine.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

import com.transactionhub.engine.merchants.AuthenticatedUser;
import com.transactionhub.engine.merchants.UserRole;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

public final class TestUsers {

    private TestUsers() {}

    /** Signs a request in as a user of the merchant, with the role's permissions, without a real token. */
    public static RequestPostProcessor signedIn(UUID merchantId, UserRole role) {
        AuthenticatedUser user = new AuthenticatedUser(UUID.randomUUID(), merchantId, "user@example.com", "Test User", role);
        return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
                role.permissions().stream().map(p -> new SimpleGrantedAuthority(p.name())).toList()));
    }
}
