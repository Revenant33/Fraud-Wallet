package com.fraudwallet.transaction.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Makes idempotency keys private to each user.
 *
 * Two users may pick the same key ("order-1"). Stored as they are, one would see the other's
 * transfer or get a conflict. So the key we store is a SHA-256 of the user id plus the key the
 * client sent: always 64 hex characters (the size of the column), and different for every user.
 */
public final class IdempotencyKeys {

    private IdempotencyKeys() {
    }

    public static String scopedTo(UUID userId, String clientKey) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest((userId + ":" + clientKey).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
