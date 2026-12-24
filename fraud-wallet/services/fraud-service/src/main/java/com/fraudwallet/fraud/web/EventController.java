package com.fraudwallet.fraud.web;

import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fraudwallet.fraud.domain.TransferHistoryRepository;

import jakarta.validation.Valid;

/**
 * Receives the events of transaction-service. Service-to-service only (under /internal, so the
 * shared secret is required and the gateway does not route it).
 *
 * Delivery is at least once, so the same event can arrive more than once: that is answered 200 as
 * well, with "stored": false, and changes nothing.
 */
@RestController
@RequestMapping("/internal/events")
public class EventController {

    private static final int SUPPORTED_SCHEMA_VERSION = 1;

    private final TransferHistoryRepository history;

    public EventController(TransferHistoryRepository history) {
        this.history = history;
    }

    @PostMapping("/transfer-completed")
    public Map<String, Boolean> transferCompleted(@Valid @RequestBody TransferCompletedRequest event) {
        if (event.schemaVersion() != SUPPORTED_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported schemaVersion.");
        }
        if (event.fromAccountId().equals(event.toAccountId())) {
            throw new IllegalArgumentException("A transfer needs two different accounts.");
        }
        int stored = history.insertIfAbsent(event.transferId(), event.fromAccountId(), event.toAccountId(),
                event.amount(), event.occurredAt());
        return Map.of("stored", stored == 1);
    }
}
