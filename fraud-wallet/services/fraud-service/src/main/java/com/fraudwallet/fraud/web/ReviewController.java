package com.fraudwallet.fraud.web;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fraudwallet.fraud.domain.CaseSource;
import com.fraudwallet.fraud.domain.CaseStatus;
import com.fraudwallet.fraud.domain.FraudCase;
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

    /**
     * The cases, paginated. All filters are optional: {@code status} (none = every case, so decided ones are
     * the history), {@code source} (RULES or MODEL), {@code from} and {@code to} (days, YYYY-MM-DD, UTC, both
     * included), {@code page} (from 0), {@code size} (at most 100) and {@code sort} (asc or desc by creation
     * time; default: the open queue oldest first, everything else newest first).
     */
    @GetMapping
    public PageResponse<CaseResponse> list(@RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller,
                                           @RequestParam(name = "status", required = false) CaseStatus status,
                                           @RequestParam(name = "source", required = false) CaseSource source,
                                           @RequestParam(name = "from", required = false)
                                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam(name = "to", required = false)
                                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           @RequestParam(name = "page", defaultValue = "0") int page,
                                           @RequestParam(name = "size", defaultValue = "20") int size,
                                           @RequestParam(name = "sort", required = false) String sort) {
        requireAnalyst(caller);
        boolean oldestFirst = oldestFirst(sort, status);
        Page<FraudCase> found = reviews.search(status, source,
                from == null ? null : from.atStartOfDay(ZoneOffset.UTC).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
                page, size, oldestFirst);
        Map<UUID, String> versions = reviews.modelVersions(found.getContent().stream().map(FraudCase::getTransferId).toList());
        return PageResponse.from(found.map(c -> CaseResponse.from(c, versions.get(c.getTransferId()))));
    }

    private static boolean oldestFirst(String sort, CaseStatus status) {
        if (sort == null) {
            return status == CaseStatus.OPEN;
        }
        return switch (sort.toLowerCase()) {
            case "asc" -> true;
            case "desc" -> false;
            default -> throw new IllegalArgumentException("sort must be asc or desc");
        };
    }

    private CaseResponse respond(FraudCase decided) {
        return CaseResponse.from(decided, reviews.modelVersions(List.of(decided.getTransferId())).get(decided.getTransferId()));
    }

    /** "This is legitimate": a held transfer is released and the money moves. */
    @PostMapping("/{id}/approve")
    public CaseResponse approve(@PathVariable("id") UUID id,
                                @RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller) {
        requireAnalyst(caller);
        return respond(reviews.decide(id, true, caller.userId()));
    }

    /** "This is fraud": a held transfer fails and nothing moves. */
    @PostMapping("/{id}/reject")
    public CaseResponse reject(@PathVariable("id") UUID id,
                               @RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller) {
        requireAnalyst(caller);
        return respond(reviews.decide(id, false, caller.userId()));
    }

    private static void requireAnalyst(CallerIdentity caller) {
        if (!caller.hasRole(ANALYST_ROLE)) {
            throw new NotAnalystException();
        }
    }
}
