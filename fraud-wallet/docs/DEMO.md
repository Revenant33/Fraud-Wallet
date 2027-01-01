# Demo script

About 12 minutes. Everything runs locally in Git Bash, through the gateway only. Rehearse it once the day before.

## Before the demo

```bash
cd /c/Users/PC/Desktop/9raya/Fraud-Wallet/fraud-wallet
docker compose up -d --build
docker compose ps                  # everything "healthy" (wait for keycloak, ~1 min)
```

Paste this helper block once into the same Git Bash window. Every scene below uses it.

```bash
KC=http://127.0.0.1:8180/realms/fraud-wallet/protocol/openid-connect/token
GW=http://127.0.0.1:8080
H='Content-Type: application/json'
tok() { curl -s -X POST $KC -d grant_type=password -d client_id=fraud-wallet-web -d username=$1 -d password=$2 | python -c "import sys,json;print(json.load(sys.stdin)['access_token'])"; }
id()  { python -c "import sys,json;print(json.load(sys.stdin)['id'])"; }
acct() { curl -s -X POST $GW/api/accounts -H "Authorization: Bearer $1" -H "$H" -d "{\"initialDeposit\":$2}" | id; }
send() { curl -s -X POST $GW/api/transfers -H "Authorization: Bearer $A" -H "$H" -H "Idempotency-Key: $(python -c 'import uuid;print(uuid.uuid4())')" -d "{\"fromAccountId\":\"$1\",\"toAccountId\":\"$2\",\"amount\":$3}"; echo; }
status() { curl -s $GW/api/accounts/$1 -H "Authorization: Bearer $2"; echo; }

A=$(tok alice alice123); B=$(tok bob bob12345); T=$(tok analyst1 analyst123)
```

Tokens last 5 minutes. If a call answers 401, run the last line again.

If you show the frontend, start it first (`cd frontend && npm run dev`, then open http://localhost:5173) and use the same three users.

---

## Scene 1: a normal transfer (1 min)

Message: the saga moves money exactly once, and only the gateway is exposed.

```bash
AF=$(acct $A 5000.00); BOB=$(acct $B 0)
send $AF $BOB 25.00          # status COMPLETED
```

Say: login happens in Keycloak, the gateway checks the JWT, adds the trusted headers, and the services refuse
calls without the shared secret. Show that without a token it is refused:
`curl -s -o /dev/null -w "%{http_code}\n" $GW/api/accounts` (401).

## Scene 2: the rules hold a large transfer, the analyst approves (2 min)

Message: fast rules before the money moves, then a human decides.

```bash
NEW=$(acct $B 0)
send $AF $NEW 3000.00        # status UNDER_REVIEW: nothing moved yet
status $AF $A                # balance unchanged (5000 - 25)
curl -s "$GW/api/review/cases?status=OPEN&size=5" -H "Authorization: Bearer $T"; echo
```

Copy the case id with `source: RULES` and the amount 3000, then:

```bash
curl -s -X POST $GW/api/review/cases/<REAL-CASE-ID>/approve -H "Authorization: Bearer $T"; echo
status $AF $A                # money moved
```

Also show that a customer cannot open the queue:
`curl -s -o /dev/null -w "%{http_code}\n" $GW/api/review/cases -H "Authorization: Bearer $A"` (403).

## Scene 3: the analyst rejects (1 min)

```bash
NEW2=$(acct $B 0)
send $AF $NEW2 2500.00       # UNDER_REVIEW
```

Take the new RULES case id from the queue, then:

```bash
curl -s -X POST $GW/api/review/cases/<REAL-CASE-ID>/reject -H "Authorization: Bearer $T"; echo
```

The transfer ends `FAILED` with `REJECTED_BY_ANALYST` and the balance is untouched. A case can only be decided
once: send the same decision again and show the 409 `CASE_ALREADY_DECIDED`.

## Scene 4: the model flags a transfer and the account is frozen (3 min)

Message: after the transfer, a trained model scores it. A very high score freezes the sender at once.

```bash
AF2=$(acct $A 1000.00); BOB2=$(acct $B 0); MULE=$(acct $B 0)
send $AF2 $BOB2 20.00; send $AF2 $BOB2 20.00; send $AF2 $BOB2 20.00   # normal behaviour
sleep 12
send $AF2 $MULE 450.00       # the jump: a stranger, 22 times her usual amount
sleep 12
status $AF2 $A               # FROZEN
docker compose logs fraud-service | grep -i frozen | tail -2
send $AF2 $BOB2 20.00        # FAILED, ACCOUNT_NOT_ACTIVE
curl -s "$GW/api/review/cases?status=OPEN&size=5" -H "Authorization: Bearer $T"; echo
```

Say: the score is about 0.9986 and the reasons are the features that pushed it up (amount against her usual
amount, transfers in the last hour, amount). The model is a logistic regression trained on synthetic data
(see `docs/ml/MODEL_CARD.md`: AUC 0.95, 98% precision and 41% recall at 0.80 on synthetic data).

Then the analyst decides. Take the MODEL case id and approve it (false alarm):

```bash
curl -s -X POST $GW/api/review/cases/<REAL-CASE-ID>/approve -H "Authorization: Bearer $T"; echo
status $AF2 $A               # ACTIVE again
```

Optional: repeat the scene and reject the case instead. Both the sender and the recipient (`$MULE`) end `FROZEN`.

## Scene 5: the fail-safe (2 min)

Message: the fraud system is never on the critical path. If it is down, transfers still work.

```bash
docker compose stop fraud-service
send $AF $BOB 10.00          # still COMPLETED (the check times out and the transfer is allowed, unchecked)
docker compose start fraud-service
```

Say: this was a decision (ADR 0005): a banking transfer must not fail because the fraud service is down. The
outbox keeps the event, so once fraud-service is back the transfer is scored later. Nothing is lost.

Optional second failure: `docker compose stop account-service`, send a transfer (stays in progress), start it
again and wait about a minute. The recovery job finishes it and the balance changes only once.

## Scene 6: the DevOps side (3 min)

Prepare before the defense: bring the cluster back with `bash infra/env.sh up` (or `az vm start`), update the
`KUBECONFIG_B64` secret if the IP changed, and re-run the CD workflow so staging and prod are green.

Show, in order:
1. GitHub Actions: build and tests with JaCoCo, SonarQube Cloud, Gitleaks, Trivy (a CRITICAL finding fails the
   build), images pushed to GHCR. Branch protection requires the checks.
2. CD: staging deploys automatically, production waits for a manual approval. The rollback workflow.
3. Infrastructure as code: Terraform creates the Azure VM, Ansible installs k3s; run `bash infra/env.sh recreate`
   or show a second Ansible run with `changed=0`.
4. Grafana and Prometheus (dashboards, the 5 alert rules), Loki for logs.
5. Security: `.trivyignore` (4 Spring CVEs with an expiry date, 2027-07-15), secrets only in GitHub secrets and
   `.env` (git-ignored), Gitleaks in CI.

## Questions to be ready for

- Why a hybrid design? Rules are fast and explainable before the money moves; the model needs history and runs
  after, so it never blocks a transfer.
- Why logistic regression? Explainable (the reasons come from its weights) and it runs in plain Python at serving.
  Gradient boosting scored higher (AUC 0.977) and is the next step.
- What if the model is down? Transfers continue; unscored transfers wait and are scored later.
- What is not built (future work)? Refund (reversal) of a confirmed fraud, Kafka, a notification service,
  retraining from analyst labels, balance-based features, TLS and network policies inside the cluster,
  automatic retry of a freeze that failed because account-service was down.
- Why synthetic data? There is no real fraud data; results prove the pipeline, not real-world accuracy.

## After the demo

`bash infra/env.sh destroy` to stop the cloud cost.
