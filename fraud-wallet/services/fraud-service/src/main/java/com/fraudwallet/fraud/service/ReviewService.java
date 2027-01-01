package com.fraudwallet.fraud.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import com.fraudwallet.fraud.client.TransactionClient;
import com.fraudwallet.fraud.domain.CaseSource;
import com.fraudwallet.fraud.domain.CaseStatus;
import com.fraudwallet.fraud.domain.FraudCase;
import com.fraudwallet.fraud.domain.FraudCaseRepository;
import com.fraudwallet.fraud.domain.RuleHit;
import com.fraudwallet.fraud.domain.TransferScore;
import com.fraudwallet.fraud.domain.TransferScoreRepository;

/**
 * The analyst's work: a queue of cases, and a decision on each.
 *
 * Two kinds of case:
 *  - RULES: the rules held a transfer before it moved. Approving releases it (the money moves),
 *    rejecting makes it fail. transaction-service is told first; the case is closed only after that
 *    worked, so if transaction-service is down the case stays OPEN and the analyst can try again.
 *  - MODEL: the model gave a high score after the transfer had completed. There is nothing to release
 *    or stop, so the decision is only recorded: approve = it was legitimate, reject = confirmed fraud.
 *    Accounts are frozen or unfrozen as a consequence (see {@link AccountFreezer}). Giving the money
 *    back is not built; it is listed as future work in the report.
 *
 * In both cases "approve" ends as DISMISSED and "reject" as CONFIRMED_FRAUD: labels that could later
 * be used to retrain the model.
 */
@Service
public class ReviewService {

    private static final Logger log = LoggerFactory.getLogger(ReviewService.class);
    static final int MAX_PAGE = 100;

    private final FraudCaseRepository cases;
    private final TransactionClient transactions;
    private final AccountFreezer freezer;
    private final TransferScoreRepository scores;
    private final Clock clock;

    public ReviewService(FraudCaseRepository cases, TransactionClient transactions, AccountFreezer freezer,
                         TransferScoreRepository scores, Clock clock) {
        this.cases = cases;
        this.transactions = transactions;
        this.freezer = freezer;
        this.scores = scores;
        this.clock = clock;
    }

    /** Opens a RULES case for a transfer the rules just held. Asking twice for the same transfer is harmless. */
    public void openCaseForHeldTransfer(UUID transferId, BigDecimal amount, List<RuleHit> hits) {
        if (cases.existsByTransferId(transferId)) {
            return;
        }
        String why = hits.stream().map(RuleHit::message).collect(Collectors.joining(" "));
        String summary = "Held by the rules (amount " + amount.toPlainString() + "). " + why;
        try {
            cases.save(FraudCase.fromRules(transferId, summary, clock.instant()));
        } catch (DataIntegrityViolationException alreadyThere) {
            log.debug("Case for transfer {} was opened at the same moment by another request", transferId);
        }
    }

    /**
     * The cases, one page at a time. Every filter is optional: no status means all cases, decided ones
     * included (a reviewed case is never deleted, so this is the history). {@code from} is inclusive and
     * {@code to} exclusive. Sorted by creation time; the open queue is worked oldest first, history newest first.
     */
    public Page<FraudCase> search(CaseStatus status, CaseSource source, Instant from, Instant to,
                                  int page, int size, boolean oldestFirst) {
        if (page < 0) {
            throw new IllegalArgumentException("page cannot be negative");
        }
        if (from != null && to != null && !from.isBefore(to)) {
            throw new IllegalArgumentException("'from' must be before 'to'");
        }
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE);

        Specification<FraudCase> spec = (root, query, cb) -> cb.conjunction();
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (source != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("source"), source));
        }
        if (from != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.<Instant>get("createdAt"), from));
        }
        if (to != null) {
            spec = spec.and((root, query, cb) -> cb.lessThan(root.<Instant>get("createdAt"), to));
        }
        Sort sort = Sort.by(oldestFirst ? Sort.Direction.ASC : Sort.Direction.DESC, "createdAt")
                .and(Sort.by(Sort.Direction.ASC, "id")); // the id breaks ties, so pages never overlap
        return cases.findAll(spec, PageRequest.of(page, safeSize, sort));
    }

    /** Which model scored each transfer (for cases the model opened). Transfers without a score are absent. */
    public Map<UUID, String> modelVersions(Collection<UUID> transferIds) {
        Map<UUID, String> versions = new HashMap<>();
        for (TransferScore score : scores.findAllById(transferIds)) {
            versions.put(score.getTransferId(), score.getModelVersion());
        }
        return versions;
    }

    /** Records the analyst's decision (see the class comment). */
    public FraudCase decide(UUID caseId, boolean approve, UUID analystId) {
        FraudCase found = cases.findById(caseId).orElseThrow(CaseNotFoundException::new);
        if (found.getStatus() != CaseStatus.OPEN) {
            throw new CaseAlreadyDecidedException();
        }
        if (found.getSource() == CaseSource.RULES) {
            try {
                if (approve) {
                    transactions.release(found.getTransferId());
                } else {
                    transactions.reject(found.getTransferId());
                }
            } catch (TransactionClient.TransferNotHeldException notHeld) {
                // The transfer already left the review (for example released by an earlier attempt whose answer
                // we never got). The analyst's decision still stands, so we record it below.
                log.warn("Transfer {} was no longer held when case {} was decided", found.getTransferId(), caseId);
            }
        }
        CaseStatus outcome = approve ? CaseStatus.DISMISSED : CaseStatus.CONFIRMED_FRAUD;
        if (cases.decideIfOpen(caseId, outcome, clock.instant(), analystId) == 0) {
            throw new CaseAlreadyDecidedException(); // a colleague decided at the same moment
        }
        FraudCase decided = cases.findById(caseId).orElseThrow(CaseNotFoundException::new);
        freezer.onDecision(decided, approve); // best effort: never blocks the decision
        return decided;
    }
}
