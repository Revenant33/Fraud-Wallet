package com.fraudwallet.fraud.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import com.fraudwallet.fraud.client.TransactionClient;
import com.fraudwallet.fraud.domain.CaseSource;
import com.fraudwallet.fraud.domain.CaseStatus;
import com.fraudwallet.fraud.domain.FraudCase;
import com.fraudwallet.fraud.domain.FraudCaseRepository;
import com.fraudwallet.fraud.domain.RuleHit;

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
    private final Clock clock;

    public ReviewService(FraudCaseRepository cases, TransactionClient transactions, AccountFreezer freezer,
                         Clock clock) {
        this.cases = cases;
        this.transactions = transactions;
        this.freezer = freezer;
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

    /** The queue, oldest first. */
    public List<FraudCase> list(CaseStatus status, int size) {
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE);
        return cases.findByStatusOrderByCreatedAtAsc(status, PageRequest.of(0, safeSize));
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
