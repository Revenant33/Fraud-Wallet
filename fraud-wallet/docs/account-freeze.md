# Account freeze

When the model is very sure a transfer is fraud, the sender's account is frozen at once. A frozen account
cannot send money, but it can still receive (a refund must always be possible). An analyst can undo a
false alarm.

## When an account is frozen or unfrozen

| Moment | What happens |
| --- | --- |
| The model scores a transfer at **0.95 or more** (`fraud.scoring.freeze-threshold`) | the **sender's** account is frozen. A case is opened too (0.80 or more) |
| An analyst **approves** (dismisses) a MODEL case whose score was 0.95 or more | the sender is **unfrozen** (false alarm) |
| An analyst **rejects** (confirms fraud on) a MODEL case | the **sender and the recipient** (the probable mule) are frozen |
| RULES cases (held before the transfer moved) | no freeze: the money never moved |

## How it works

```
fraud-service (ScoringPoller / ReviewService)
    -> AccountFreezer (decides when)
        -> AccountClient -> POST /internal/accounts/{id}/freeze | /unfreeze   (account-service)
```

- The internal endpoints need the shared secret (`X-Internal-Auth`) and are never routed by the gateway,
  so customers cannot freeze anything.
- Freeze and unfreeze are safe to repeat. The account row is locked first, so a debit running at the same
  moment is either finished before the freeze or refused after it.
- A closed account stays closed (freeze/unfreeze are ignored for it).
- **Best effort**: if account-service is down, fraud-service logs a warning and carries on. Scoring and the
  analyst's decision are never blocked. A missed freeze is not retried automatically (stated limitation);
  calling the endpoint again fixes it.

## Try it (Git Bash, stack running, model score >= 0.95 needs a burst)

Send 6 quick transfers from one account to a new recipient (as in the review-queue guide), wait ~10 s, then:

```bash
docker compose logs fraud-service | grep -i "frozen"
# the next transfer from that account fails with ACCOUNT_NOT_ACTIVE
```

To undo by hand, approve the case as the analyst (it unfreezes the sender), or call the endpoint from inside the network:

```bash
docker compose exec fraud-service sh -c 'wget -qO- --post-data="" --header "X-Internal-Auth: $INTERNAL_SHARED_SECRET" http://account-service:8080/internal/accounts/ACCOUNT-ID/unfreeze'
```

(replace ACCOUNT-ID with the real account id).

## Not built: refund of a confirmed fraud

Reversing the money needs a new kind of transfer (recipient back to sender), a new status, a migration,
partial recovery when the recipient already spent it, and idempotency for both money moves. It is future work.
