package com.fraudwallet.fraud.web;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fraudwallet.fraud.domain.Decision;
import com.fraudwallet.fraud.service.ReviewService;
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
    private final ReviewService reviews;

    public CheckController(RuleEngine engine, ReviewService reviews) {
        this.engine = engine;
        this.reviews = reviews;
    }

    @PostMapping("/check")
    public CheckResponse check(@Valid @RequestBody CheckRequest request) {
        if (request.fromAccountId().equals(request.toAccountId())) {
            throw new IllegalArgumentException("A transfer needs two different accounts.");
        }
        RuleEngine.Result result = engine.evaluate(request.fromAccountId(), request.toAccountId(), request.amount());
        if (result.decision() == Decision.HOLD && request.transferId() != null) {
            // The transfer will wait under review: make sure an analyst can find it.
            reviews.openCaseForHeldTransfer(request.transferId(), request.amount(), result.hits());
        }
        return CheckResponse.from(result);
    }
}
