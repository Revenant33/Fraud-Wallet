package com.fraudwallet.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

class IdentityHeadersFilterTest {

    @Test
    void forwardsTheVerifiedIdentity_andDropsForgedHeaders() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none")
                .subject("user-1").claim("realm_access", Map.of("roles", List.of("customer"))).build();
        JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_customer")));

        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/accounts")
                .header("X-User-Id", "forged-user")
                .header("X-Internal-Auth", "forged-secret")
                .header("Authorization", "Bearer abc")
                .build());

        AtomicReference<ServerWebExchange> seen = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            seen.set(ex);
            return Mono.empty();
        };

        new IdentityHeadersFilter("s3cret").filter(exchange, chain)
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(auth))
                .block();

        HttpHeaders headers = seen.get().getRequest().getHeaders();
        assertThat(headers.getFirst("X-User-Id")).isEqualTo("user-1");
        assertThat(headers.getFirst("X-User-Roles")).isEqualTo("customer");
        assertThat(headers.getFirst("X-Internal-Auth")).isEqualTo("s3cret");
        assertThat(headers.containsKey("Authorization")).isFalse();
    }
}