package com.fraudwallet.fraud.web;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fraudwallet.fraud.domain.CaseStatus;
import com.fraudwallet.fraud.security.CallerIdentity;
import com.fraudwallet.fraud.security.GatewayAuthFilter;
import com.fraudwallet.fraud.service.ReviewService;

/**
 * The analyst's review queue. Reached through the gateway (/api/review/**), which only lets the
 * "analyst" role in; we check the role again here, so a mistake in one place does not open the door.
 */
@RestController
@RequestMapping("/api/review/cases")
public class ReviewController {

    static final String ANALYST_ROLE = "analyst";

    private final ReviewService reviews;

    public ReviewController(ReviewService reviews) {
        this.reviews = reviews;
    }

    /** The queue, oldest first. {@code status} defaults to OPEN. */
    @GetMapping
    public List<CaseResponse> list(@RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller,
                                   @RequestParam(name = "status", defaultValue = "OPEN") CaseStatus status,
                                   @RequestParam(name = "size", defaultValue = "50") int size) {
        requireAnalyst(caller);
        return reviews.list(status, size).stream().map(CaseResponse::from).toList();
    }

    /** "This is legitimate": a held transfer is released and the money moves. */
    @PostMapping("/{id}/approve")
    public CaseResponse approve(@PathVariable("id") UUID id,
                                @RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller) {
        requireAnalyst(caller);
        return CaseResponse.from(reviews.decide(id, true, caller.userId()));
    }

    /** "This is fraud": a held transfer fails and nothing moves. */
    @PostMapping("/{id}/reject")
    public CaseResponse reject(@PathVariable("id") UUID id,
                               @RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller) {
        requireAnalyst(caller);
        return CaseResponse.from(reviews.decide(id, false, caller.userId()));
    }

    private static void requireAnalyst(CallerIdentity caller) {
        if (!caller.hasRole(ANALYST_ROLE)) {
            throw new NotAnalystException();
        }
    }
}
