package com.transactionhub.engine.idempotency;

import com.transactionhub.engine.common.error.ApiError;
import com.transactionhub.engine.common.error.ErrorType;
import com.transactionhub.engine.common.web.RequestIdFilter;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import tools.jackson.databind.json.JsonMapper;

// runs after Spring Security so we know which merchant is asking
@Component
class IdempotencyFilter extends OncePerRequestFilter {

    static final String HEADER = "Idempotency-Key";
    static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private static final Pattern VALID_KEY = Pattern.compile("^[\\x21-\\x7E]{1,255}$");

    private final IdempotencyKeys keys;
    private final JsonMapper json;

    IdempotencyFilter(IdempotencyKeys keys, JsonMapper json) {
        this.keys = keys;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || request.getHeader(HEADER) == null
                || !request.getRequestURI().startsWith("/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        AuthenticatedUser user = currentUser();
        if (user == null) {
            // sign up and sign in have no merchant yet
            chain.doFilter(request, response);
            return;
        }
        String key = request.getHeader(HEADER);
        if (!VALID_KEY.matcher(key).matches()) {
            writeError(request, response, HttpStatus.BAD_REQUEST, ErrorType.IDEMPOTENCY, "idempotency_key_invalid",
                    "Idempotency-Key must be 1 to 255 visible characters with no spaces");
            return;
        }

        CachedBodyRequest cachedRequest = new CachedBodyRequest(request, request.getInputStream().readAllBytes());
        String fingerprint = RequestFingerprint.of(request.getMethod(), request.getRequestURI(), cachedRequest.body());

        switch (keys.claim(user.merchantId(), key, request.getMethod(), request.getRequestURI(), fingerprint)) {
            case IdempotencyKeys.Stored stored -> {
                response.setStatus(stored.status());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setHeader(REPLAYED_HEADER, "true");
                response.getOutputStream().write(stored.body().getBytes(StandardCharsets.UTF_8));
            }
            case IdempotencyKeys.InProgress inProgress -> writeError(request, response, HttpStatus.CONFLICT,
                    ErrorType.IDEMPOTENCY, "idempotency_key_in_use",
                    "A request with this Idempotency-Key is still running. Try again in a moment.");
            case IdempotencyKeys.Reused reused -> writeError(request, response, HttpStatus.UNPROCESSABLE_CONTENT,
                    ErrorType.IDEMPOTENCY, "idempotency_key_reused",
                    "This Idempotency-Key was already used for a different request. Use a new key.");
            case IdempotencyKeys.Claimed claimed -> runOnce(cachedRequest, response, chain, claimed);
        }
    }

    private void runOnce(HttpServletRequest request, HttpServletResponse response, FilterChain chain,
            IdempotencyKeys.Claimed claimed) throws ServletException, IOException {
        var cached = new ContentCachingResponseWrapper(response);
        boolean saved = false;
        try {
            chain.doFilter(request, cached);
            // a 5xx means nothing safe to replay, so the key is freed for a real retry
            if (cached.getStatus() < 500) {
                keys.complete(claimed.id(), cached.getStatus(),
                        new String(cached.getContentAsByteArray(), StandardCharsets.UTF_8));
                saved = true;
            }
        } finally {
            if (!saved) {
                keys.release(claimed.id());
            }
            cached.copyBodyToResponse();
        }
    }

    private static AuthenticatedUser currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuthenticatedUser user ? user : null;
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
            ErrorType type, String code, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(),
                ApiError.of(type, code, message, null, RequestIdFilter.current(request)));
    }
}
