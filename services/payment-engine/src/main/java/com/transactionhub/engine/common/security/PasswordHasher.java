package com.transactionhub.engine.common.security;

import com.transactionhub.engine.common.error.ApiException;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Applies the password rules and hashes passwords, so every caller follows the same policy. */
@Component
public class PasswordHasher {

    private static final int MIN_CHARACTERS = 12;

    /** BCrypt only reads the first 72 bytes. Accepting more would silently ignore the rest. */
    private static final int MAX_BYTES = 72;

    private final PasswordEncoder encoder;

    PasswordHasher(PasswordEncoder encoder) {
        this.encoder = encoder;
    }

    public String hash(String password) {
        if (password.codePointCount(0, password.length()) < MIN_CHARACTERS) {
            throw ApiException.invalid("password_too_short",
                    "password must be at least " + MIN_CHARACTERS + " characters", "password");
        }
        if (isTooLong(password)) {
            throw ApiException.invalid("password_too_long",
                    "password must be at most " + MAX_BYTES + " bytes", "password");
        }
        return encoder.encode(password);
    }

    public boolean matches(String password, String hash) {
        return !isTooLong(password) && encoder.matches(password, hash);
    }

    private static boolean isTooLong(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
    }
}
