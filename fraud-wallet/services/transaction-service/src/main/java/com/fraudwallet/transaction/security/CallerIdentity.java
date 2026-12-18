package com.fraudwallet.transaction.security;

import java.util.Set;
import java.util.UUID;

/**
 * Who is calling, as told by the API gateway after it verified the user's login token.
 */
public record CallerIdentity(UUID userId, Set<String> roles) {

    public boolean hasRole(String role) {
        return roles.contains(role);
    }
}
