package com.fraudwallet.account.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** The filter on its own: no Spring context, no database. */
class GatewayAuthFilterTest {

    private final GatewayAuthFilter filter = new GatewayAuthFilter("s3cret");

    @Test
    void aValidGatewayRequest_getsAnIdentity_andPassesThrough() throws Exception {
        UUID user = UUID.randomUUID();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/accounts");
        request.addHeader("X-Internal-Auth", "s3cret");
        request.addHeader("X-User-Id", user.toString());
        request.addHeader("X-User-Roles", "customer,analyst");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        CallerIdentity caller = (CallerIdentity) request.getAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE);
        assertThat(chain.getRequest()).isNotNull(); // the chain was called
        assertThat(caller.userId()).isEqualTo(user);
        assertThat(caller.hasRole("analyst")).isTrue();
        assertThat(caller.hasRole("admin")).isFalse();
    }

    @Test
    void aWrongSecret_isRejected_andNothingGoesThrough() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/accounts");
        request.addHeader("X-Internal-Auth", "guess");
        request.addHeader("X-User-Id", UUID.randomUUID().toString());
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull(); // the chain was never called
    }

    @Test
    void healthChecks_areNotFiltered() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void internalRequests_needTheSecret_butNoUserId() throws Exception {
        MockHttpServletRequest ok = new MockHttpServletRequest("GET", "/internal/accounts/x");
        ok.addHeader("X-Internal-Auth", "s3cret");
        MockFilterChain okChain = new MockFilterChain();
        MockHttpServletResponse okResponse = new MockHttpServletResponse();
        filter.doFilter(ok, okResponse, okChain);
        assertThat(okChain.getRequest()).isNotNull();

        MockHttpServletRequest bad = new MockHttpServletRequest("GET", "/internal/accounts/x");
        MockFilterChain badChain = new MockFilterChain();
        MockHttpServletResponse badResponse = new MockHttpServletResponse();
        filter.doFilter(bad, badResponse, badChain);
        assertThat(badResponse.getStatus()).isEqualTo(401);
        assertThat(badChain.getRequest()).isNull();
    }
}
