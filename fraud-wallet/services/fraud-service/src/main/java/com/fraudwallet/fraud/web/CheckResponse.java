package com.fraudwallet.fraud.web;

import java.util.List;

import com.fraudwallet.fraud.domain.Decision;
import com.fraudwallet.fraud.domain.RuleHit;
import com.fraudwallet.fraud.service.RuleEngine;

public record CheckResponse(Decision decision, List<RuleHit> rules) {

    public static CheckResponse from(RuleEngine.Result result) {
        return new CheckResponse(result.decision(), result.hits());
    }
}
