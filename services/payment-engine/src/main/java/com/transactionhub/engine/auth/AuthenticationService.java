package com.transactionhub.engine.auth;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.error.ErrorType;
import com.transactionhub.engine.merchants.MerchantStatus;
import com.transactionhub.engine.merchants.User;
import com.transactionhub.engine.merchants.UserRepository;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthenticationService {

    /** BCrypt only reads the first 72 bytes, so longer passwords are never accepted. */
    private static final int MAX_PASSWORD_BYTES = 72;

    private final UserRepository users;
    private final UserSessionRepository sessions;
    private final PasswordEncoder passwordEncoder;
    private final Duration sessionTtl;
    private final String unknownUserHash;

    AuthenticationService(
            UserRepository users,
            UserSessionRepository sessions,
            PasswordEncoder passwordEncoder,
            @Value("${transactionhub.auth.session-ttl}") Duration sessionTtl) {
        this.users = users;
        this.sessions = sessions;
        this.passwordEncoder = passwordEncoder;
        this.sessionTtl = sessionTtl;
        this.unknownUserHash = passwordEncoder.encode(SessionToken.generate());
    }

    public record Login(String token, Instant expiresAt, AuthenticatedUser user) {}

    @Transactional
    public Login login(String email, String password) {
        Optional<User> found = users.findByEmail(User.normalizeEmail(email));
        // Unknown emails still pay for a hash check, so response time does not reveal which emails exist.
        String expectedHash = found.map(User::getPasswordHash).orElse(unknownUserHash);
        boolean passwordMatches = password.getBytes(StandardCharsets.UTF_8).length <= MAX_PASSWORD_BYTES
                && passwordEncoder.matches(password, expectedHash);
        if (found.isEmpty() || !passwordMatches) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorType.AUTHENTICATION, "invalid_credentials",
                    "Email or password is incorrect", null);
        }

        User user = found.get();
        if (user.getMerchant().getStatus() != MerchantStatus.ACTIVE) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorType.PERMISSION, "merchant_suspended",
                    "This merchant account is suspended", null);
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant expiresAt = now.plus(sessionTtl);
        String token = SessionToken.generate();
        sessions.deleteExpired(user.getId(), now);
        sessions.save(new UserSession(SessionToken.hash(token), user, now, expiresAt));
        return new Login(token, expiresAt, AuthenticatedUser.from(user));
    }

    @Transactional(readOnly = true)
    public Optional<AuthenticatedUser> authenticate(String token) {
        return sessions.findActive(SessionToken.hash(token), Instant.now())
                .map(session -> AuthenticatedUser.from(session.getUser()));
    }

    @Transactional
    public void logout(String token) {
        sessions.deleteByTokenHash(SessionToken.hash(token));
    }
}
