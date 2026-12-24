package com.fraudwallet.fraud.web;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fraudwallet.fraud.service.RuleEngine;

import jakarta.validation.Valid;

/**
 * Called by transaction-service just before it moves money. Service-to-service only: it is under
 * /internal, so the gateway does not route it and the shared secret is required.
 */
@RestController
@RequestMapping("/internal")
public class CheckController {

    private final RuleEngine engine;

    public CheckController(RuleEngine engine) {
        this.engine = engine;
    }

    @PostMapping("/check")
    public CheckResponse check(@Valid @RequestBody CheckRequest request) {
        if (request.fromAccountId().equals(request.toAccountId())) {
            throw new IllegalArgumentException("A transfer needs two different accounts.");
        }
        return CheckResponse.from(engine.evaluate(request.fromAccountId(), request.toAccountId(), request.amount()));
    }
}
