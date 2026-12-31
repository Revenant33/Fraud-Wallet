package com.fraudwallet.transaction.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class GatewayAuthFilterTest {

    private final GatewayAuthFilter filter = new GatewayAuthFilter("test-secret");
    private final UUID user = UUID.randomUUID();

    private MockHttpServletResponse call(String path, String secret, String userId) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        if (secret != null) request.addHeader("X-Internal-Auth", secret);
        if (userId != null) request.addHeader("X-User-Id", userId);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    void rightSecretAndUser_passes() throws Exception {
        assertThat(call("/api/transfers", "test-secret", user.toString()).getStatus()).isEqualTo(200);
    }

    @Test
    void missingOrWrongSecret_is401() throws Exception {
        assertThat(call("/api/transfers", null, user.toString()).getStatus()).isEqualTo(401);
        assertThat(call("/api/transfers", "nope", user.toString()).getStatus()).isEqualTo(401);
    }

    @Test
    void missingOrBadUserId_is401() throws Exception {
        assertThat(call("/api/transfers", "test-secret", null).getStatus()).isEqualTo(401);
        assertThat(call("/api/transfers", "test-secret", "not-a-uuid").getStatus()).isEqualTo(401);
    }

    @Test
    void internalCalls_needTheSecret_butNoUser() throws Exception {
        assertThat(call("/internal/transfers/x/release", "test-secret", null).getStatus()).isEqualTo(200);
        assertThat(call("/internal/transfers/x/release", null, user.toString()).getStatus()).isEqualTo(401);
        assertThat(call("/internal/transfers/x/release", "nope", null).getStatus()).isEqualTo(401);
    }

    @Test
    void healthChecksStayOpen() throws Exception {
        assertThat(call("/actuator/health", null, null).getStatus()).isEqualTo(200);
    }
}
