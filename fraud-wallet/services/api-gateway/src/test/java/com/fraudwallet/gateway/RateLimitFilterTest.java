package com.fraudwallet.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import reactor.core.publisher.Mono;

/** The limiter on its own: no Spring context, and a clock the test moves by hand. */
class RateLimitFilterTest {

    /** A clock the test can move forward. */
    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-12-18T12:00:00Z");

        void advanceSeconds(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final TestClock clock = new TestClock();
    private final AtomicInteger reachedBackend = new AtomicInteger();
    private final GatewayFilterChain chain = exchange -> {
        reachedBackend.incrementAndGet();
        return Mono.empty();
    };

    private MockServerWebExchange request(String method, String path, UUID user) {
        MockServerHttpRequest.BaseBuilder<?> builder = "POST".equals(method)
                ? MockServerHttpRequest.post(path) : MockServerHttpRequest.get(path);
        if (user != null) {
            builder.header("X-User-Id", user.toString());
        }
        return MockServerWebExchange.from(builder.build());
    }

    private HttpStatus send(RateLimitFilter filter, String method, String path, UUID user) {
        MockServerWebExchange exchange = request(method, path, user);
        filter.filter(exchange, chain).block();
        return exchange.getResponse().getStatusCode() == null
                ? HttpStatus.OK : HttpStatus.valueOf(exchange.getResponse().getStatusCode().value());
    }

    @Test
    void requestsUpToTheLimitPass_thenTheNextOneGets429WithRetryAfter() {
        RateLimitFilter filter = new RateLimitFilter(3, 10, clock);
        UUID alice = UUID.randomUUID();

        for (int i = 0; i < 3; i++) {
            assertThat(send(filter, "GET", "/api/accounts", alice)).isEqualTo(HttpStatus.OK);
        }
        MockServerWebExchange fourth = request("GET", "/api/accounts", alice);
        filter.filter(fourth, chain).block();

        assertThat(fourth.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(fourth.getResponse().getHeaders().getFirst("Retry-After")).isEqualTo("60");
        assertThat(reachedBackend.get()).isEqualTo(3); // the refused request never went further
    }

    @Test
    void eachUserHasTheirOwnCount() {
        RateLimitFilter filter = new RateLimitFilter(1, 10, clock);

        assertThat(send(filter, "GET", "/api/accounts", UUID.randomUUID())).isEqualTo(HttpStatus.OK);
        assertThat(send(filter, "GET", "/api/accounts", UUID.randomUUID())).isEqualTo(HttpStatus.OK);
    }

    @Test
    void theCountStartsOverInTheNextMinute() {
        RateLimitFilter filter = new RateLimitFilter(1, 10, clock);
        UUID alice = UUID.randomUUID();

        assertThat(send(filter, "GET", "/api/accounts", alice)).isEqualTo(HttpStatus.OK);
        assertThat(send(filter, "GET", "/api/accounts", alice)).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        clock.advanceSeconds(60);

        assertThat(send(filter, "GET", "/api/accounts", alice)).isEqualTo(HttpStatus.OK);
    }

    @Test
    void creatingTransfersHasAStricterLimit_thatReadingDoesNotUse() {
        RateLimitFilter filter = new RateLimitFilter(100, 2, clock);
        UUID alice = UUID.randomUUID();

        assertThat(send(filter, "POST", "/api/transfers", alice)).isEqualTo(HttpStatus.OK);
        assertThat(send(filter, "POST", "/api/transfers", alice)).isEqualTo(HttpStatus.OK);
        assertThat(send(filter, "POST", "/api/transfers", alice)).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // Reading is still fine: only creating transfers was limited this much.
        assertThat(send(filter, "GET", "/api/transfers", alice)).isEqualTo(HttpStatus.OK);
    }

    @Test
    void retryAfterShrinksAsTheMinuteGoesBy() {
        RateLimitFilter filter = new RateLimitFilter(1, 10, clock);
        UUID alice = UUID.randomUUID();
        send(filter, "GET", "/api/accounts", alice);
        clock.advanceSeconds(45);

        MockServerWebExchange refused = request("GET", "/api/accounts", alice);
        filter.filter(refused, chain).block();

        assertThat(refused.getResponse().getHeaders().getFirst("Retry-After")).isEqualTo("15");
    }

    @Test
    void requestsWithoutAUserIdAreLeftAlone() {
        RateLimitFilter filter = new RateLimitFilter(1, 1, clock);

        for (int i = 0; i < 5; i++) {
            assertThat(send(filter, "GET", "/api/accounts", null)).isEqualTo(HttpStatus.OK);
        }
    }
}
