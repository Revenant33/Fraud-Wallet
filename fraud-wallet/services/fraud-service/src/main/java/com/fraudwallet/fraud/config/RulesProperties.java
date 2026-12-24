package com.fraudwallet.fraud.config;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Thresholds of the fast rules. Every value has a default, and every one can be changed in
 * application.yml or with an environment variable (for example FRAUD_RULES_HOLD_AMOUNT=1000),
 * so they can be tuned without touching the code.
 */
@ConfigurationProperties(prefix = "fraud.rules")
public record RulesProperties(
        /** An amount above this is held for review. */
        @DefaultValue("2000.00") BigDecimal holdAmount,
        /** An amount above this is refused. */
        @DefaultValue("10000.00") BigDecimal blockAmount,
        /** Velocity: look back this many minutes... */
        @DefaultValue("10") int velocityWindowMinutes,
        /** ...and hold the transfer if the sender already made this many in that window. */
        @DefaultValue("5") int velocityMaxTransfers,
        /** A first transfer to a recipient above this amount is held. */
        @DefaultValue("500.00") BigDecimal newRecipientAmount,
        /** Accounts that can neither send nor receive. */
        Set<UUID> blockedAccounts
) {
    public RulesProperties {
        blockedAccounts = blockedAccounts == null ? Set.of() : Set.copyOf(blockedAccounts);
    }
}
