package com.fraudwallet.fraud.service;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fraudwallet.fraud.client.AccountClient;
import com.fraudwallet.fraud.domain.CaseSource;
import com.fraudwallet.fraud.domain.FraudCase;
import com.fraudwallet.fraud.domain.TransferHistory;
import com.fraudwallet.fraud.domain.TransferHistoryRepository;

/**
 * Decides when an account is frozen, and does it. Three moments:
 *
 *  1. The model scores a transfer at or above the freeze threshold (default 0.95): the SENDER's
 *     account is frozen at once, before an analyst looks at it, so a takeover cannot keep draining it.
 *  2. An analyst approves (dismisses) such a case: it was a false alarm, so the sender is unfrozen.
 *  3. An analyst rejects (confirms fraud on) a MODEL case: both the sender and the recipient (the
 *     probable mule) are frozen.
 *
 * Everything here is best effort. If account-service cannot be reached we only log it: a freeze must
 * never stop scoring or an analyst's decision. The cost is that a missed freeze is not retried (a
 * limitation we state in the report); freezing is also safe to repeat by hand.
 */
@Service
public class AccountFreezer {

    private static final Logger log = LoggerFactory.getLogger(AccountFreezer.class);

    private final AccountClient accounts;
    private final TransferHistoryRepository history;
    private final BigDecimal freezeThreshold;

    public AccountFreezer(AccountClient accounts, TransferHistoryRepository history,
                          @Value("${fraud.scoring.freeze-threshold:0.95}") BigDecimal freezeThreshold) {
        this.accounts = accounts;
        this.history = history;
        this.freezeThreshold = freezeThreshold;
    }

    /** Called right after a transfer was scored. */
    public void onScored(TransferHistory transfer, BigDecimal score) {
        if (score.compareTo(freezeThreshold) >= 0) {
            attempt(true, transfer.getFromAccountId(), "score " + score + " on transfer " + transfer.getTransferId());
        }
    }

    /** Called after an analyst decided a case (only once per case). RULES cases never freeze anything. */
    public void onDecision(FraudCase decided, boolean approve) {
        if (decided.getSource() != CaseSource.MODEL) {
            return;
        }
        Optional<TransferHistory> transfer = history.findById(decided.getTransferId());
        if (transfer.isEmpty()) {
            return; // no history row, so we do not know the accounts
        }
        if (approve) {
            // Only undo a freeze that this case could have caused.
            if (decided.getScore() != null && decided.getScore().compareTo(freezeThreshold) >= 0) {
                attempt(false, transfer.get().getFromAccountId(), "case " + decided.getId() + " dismissed");
            }
        } else {
            String why = "case " + decided.getId() + " confirmed as fraud";
            attempt(true, transfer.get().getFromAccountId(), why);
            attempt(true, transfer.get().getToAccountId(), why);
        }
    }

    private void attempt(boolean freeze, UUID accountId, String why) {
        try {
            boolean done = freeze ? accounts.freeze(accountId) : accounts.unfreeze(accountId);
            log.info("Account {} {} ({})", accountId, freeze ? (done ? "frozen" : "not frozen (unknown or closed)")
                    : (done ? "unfrozen" : "not unfrozen (unknown or closed)"), why);
        } catch (AccountClient.AccountUnavailableException unavailable) {
            log.warn("Could not {} account {} ({}): {}", freeze ? "freeze" : "unfreeze", accountId, why,
                    unavailable.getMessage());
        }
    }
}
