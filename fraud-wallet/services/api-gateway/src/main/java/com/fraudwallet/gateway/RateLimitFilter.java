package com.fraudwallet.gateway;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/**
 * Limits how many requests one user may send per minute.
 *
 * Why: without a limit, one user (or one stolen token) could hammer the system: spam transfers,
 * or send thousands of requests to guess account ids. Past the limit we answer 429 "Too Many
 * Requests" with a Retry-After header saying how many seconds to wait.
 *
 * Two limits are applied per user, counted separately:
 *  - all requests: default 120 per minute;
 *  - creating transfers (POST /api/transfers): default 10 per minute, because that is the
 *    action that moves money and the one fraud-service will care about.
 *
 * It counts in a fixed one-minute window kept in memory. That is simple and enough for one
 * gateway. With several gateway instances each would count on its own, so the shared store
 * (for example Redis) would be needed; this goes in the report as future work.
 *
 * Runs right after IdentityHeadersFilter, so the X-User-Id it reads is the one the gateway
 * itself set from the verified token (a client cannot choose it).
 */
@Component
public class RateLimitFilter implements GlobalFilter, Ordered {

    private static final String USER_ID_HEADER = "X-User-Id";
    private static final long WINDOW_SECONDS = 60;
    private static final int CLEANUP_THRESHOLD = 10_000;

    /** How many requests a key has made in one minute. */
    private record Window(long minute, AtomicInteger count) {
    }

    private final int requestsPerMinute;
    private final int transfersPerMinute;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    @Autowired
    public RateLimitFilter(@Value("${rate-limit.requests-per-minute:120}") int requestsPerMinute,
                           @Value("${rate-limit.transfers-per-minute:10}") int transfersPerMinute) {
        this(requestsPerMinute, transfersPerMinute, Clock.systemUTC());
    }

    /** For tests, which control the clock. */
    RateLimitFilter(int requestsPerMinute, int transfersPerMinute, Clock clock) {
        this.requestsPerMinute = requestsPerMinute;
        this.transfersPerMinute = transfersPerMinute;
        this.clock = clock;
    }

    @Override
    public int getOrder() {
        // Right after IdentityHeadersFilter (HIGHEST_PRECEDENCE + 10).
        return Ordered.HIGHEST_PRECEDENCE + 20;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String userId = exchange.getRequest().getHeaders().getFirst(USER_ID_HEADER);
        if (userId == null) {
            return chain.filter(exchange); // not authenticated: the security layer already handled it
        }

        long nowSeconds = clock.millis() / 1000;
        long minute = nowSeconds / WINDOW_SECONDS;
        long retryAfter = WINDOW_SECONDS - (nowSeconds % WINDOW_SECONDS);

        boolean allowed = withinLimit("all:" + userId, minute, requestsPerMinute);
        if (allowed && isTransferCreation(exchange)) {
            allowed = withinLimit("transfers:" + userId, minute, transfersPerMinute);
        }
        if (allowed) {
            return chain.filter(exchange);
        }

        exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
        return exchange.getResponse().setComplete();
    }

    private static boolean isTransferCreation(ServerWebExchange exchange) {
        return exchange.getRequest().getMethod() == HttpMethod.POST
                && "/api/transfers".equals(exchange.getRequest().getPath().value());
    }

    /** Counts this request and says whether it is still within the limit for the current minute. */
    private boolean withinLimit(String key, long minute, int limit) {
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(window -> window.minute() < minute); // forget old minutes
        }
        Window window = windows.compute(key, (k, old) ->
                old == null || old.minute() != minute ? new Window(minute, new AtomicInteger()) : old);
        return window.count().incrementAndGet() <= limit;
    }
}
