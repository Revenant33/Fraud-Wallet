package com.fraudwallet.transaction.support;

import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * In tests, every MockMvc request comes "from the gateway" as TEST_USER unless the test sets its
 * own headers. This stands in for the gateway, so existing tests do not repeat the headers.
 */
@Configuration
public class TestCallerConfig {

    @Bean
    MockMvcBuilderCustomizer gatewayHeaders() {
        return builder -> builder.defaultRequest(MockMvcRequestBuilders.get("/")
                .header("X-Internal-Auth", "test-secret")
                .header("X-User-Id", FakeAccountService.TEST_USER.toString())
                .header("X-User-Roles", "customer"));
    }
}
