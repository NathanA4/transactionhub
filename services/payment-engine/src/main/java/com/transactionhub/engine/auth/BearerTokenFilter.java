package com.transactionhub.engine.auth;

import com.transactionhub.engine.merchants.AuthenticatedUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Signs the request in when it carries a valid session token. A missing or invalid token is not an
 * error here: the request continues unauthenticated and is rejected if the endpoint needs a user.
 */
class BearerTokenFilter extends OncePerRequestFilter {

    private static final String SCHEME = "Bearer ";

    private final AuthenticationService authenticationService;

    BearerTokenFilter(AuthenticationService authenticationService) {
        this.authenticationService = authenticationService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, SCHEME, 0, SCHEME.length())) {
            String token = header.substring(SCHEME.length()).strip();
            authenticationService.authenticate(token).ifPresent(user -> signIn(user, token));
        }
        chain.doFilter(request, response);
    }

    private static void signIn(AuthenticatedUser user, String token) {
        List<SimpleGrantedAuthority> authorities = user.role().permissions().stream()
                .map(permission -> new SimpleGrantedAuthority(permission.name()))
                .toList();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                user, token, authorities));
        SecurityContextHolder.setContext(context);
    }
}
