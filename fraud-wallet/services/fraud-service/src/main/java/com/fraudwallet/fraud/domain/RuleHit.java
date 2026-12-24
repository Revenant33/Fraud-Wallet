package com.fraudwallet.fraud.domain;

/** One rule that fired: a stable code for machines, a sentence for the analyst, and what it asks for. */
public record RuleHit(String code, Decision decision, String message) {
}
