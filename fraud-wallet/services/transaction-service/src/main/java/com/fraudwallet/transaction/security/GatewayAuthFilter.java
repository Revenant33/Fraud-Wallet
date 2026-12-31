package com.fraudwallet.transaction.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Accepts customer-facing requests (/api/**) only when they come from the API gateway.
 *
 * The gateway verifies the user's token, then calls us with three headers: the shared secret
 * (proof that the call comes from the gateway), the user's id and the user's roles. Without
 * the right secret we answer 401, so nobody can reach us directly and pretend to be someone.
 *
 * Service-to-service requests (/internal/**, for example fraud-service releasing a held transfer)
 * carry the secret but no user: they act for the platform, not for a customer.
 *
 * Health checks (/actuator/**) stay open.
 */
@Component
public class GatewayAuthFilter extends OncePerRequestFilter {

    /** Name under which the caller is stored on the request, for the controllers to read. */
    public static final String CALLER_ATTRIBUTE = "fraudwallet.caller";

    public static final String INTERNAL_AUTH_HEADER = "X-Internal-Auth";
    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USER_ROLES_HEADER = "X-User-Roles";

    private final byte[] secret;

    public GatewayAuthFilter(@Value("${internal.shared-secret}") String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/") && !path.startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!secretMatches(request.getHeader(INTERNAL_AUTH_HEADER))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        if (request.getRequestURI().startsWith("/internal/")) {
            chain.doFilter(request, response); // a service (fraud-service), not a customer: no user id expected
            return;
        }
        UUID userId = parseUserId(request.getHeader(USER_ID_HEADER));
        if (userId == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        request.setAttribute(CALLER_ATTRIBUTE, new CallerIdentity(userId, parseRoles(request.getHeader(USER_ROLES_HEADER))));
        chain.doFilter(request, response);
    }

    /** Compares in constant time, so the time taken does not reveal how much of the secret matched. */
    private boolean secretMatches(String provided) {
        return provided != null && MessageDigest.isEqual(secret, provided.getBytes(StandardCharsets.UTF_8));
    }

    private static UUID parseUserId(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
    }

    private static Set<String> parseRoles(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }
}
