# Analyst dashboard API

Three read-only views for the analyst dashboard. All go through the gateway (`/api/review/**`), need a valid
login and the `analyst` role (the gateway checks it, and fraud-service checks it again). Nothing here changes
data: approving or rejecting a case is still `POST /api/review/cases/{id}/approve|reject`.

| Endpoint | What it is for |
| --- | --- |
| `GET /api/review/cases` | the review queue **and** the history of decided cases, with filters and pages |
| `GET /api/review/analytics?days=30` | counts, daily trend and score statistics, computed from stored data |
| `GET /api/review/model` | the model's identity and its **offline** evaluation (synthetic data) |

## Cases: `GET /api/review/cases`

Every parameter is optional.

| Parameter | Meaning |
| --- | --- |
| `status` | `OPEN`, `DISMISSED` (analyst approved) or `CONFIRMED_FRAUD` (analyst rejected). **Leave it out for all cases.** |
| `source` | `RULES` or `MODEL`: who raised the case |
| `from`, `to` | days `YYYY-MM-DD` (UTC), both included, by creation date |
| `page`, `size` | page number from 0 (default 0), page size (default 20, at most 100) |
| `sort` | `asc` or `desc` by creation time. Default: the open queue is oldest first, everything else newest first |

A reviewed case is never deleted or overwritten: its source, score and summary stay as the detection wrote them;
the decision only adds `status`, `decidedAt` and `decidedBy` (taken from the login, never from the request).

```json
{
  "content": [
    {
      "id": "fb7fb5dc-22bb-4099-89c4-cf64974fe348",
      "transferId": "f275d9fb-4c39-402d-b6e6-f1fa36ffe48c",
      "source": "MODEL",
      "status": "DISMISSED",
      "score": 0.9986,
      "summary": "Model lr-v1-2026-12-30 scored 0.9986 (amount_vs_user_avg, tx_count_1h, amount)",
      "createdAt": "2026-12-31T20:53:13.751415Z",
      "decidedAt": "2026-12-31T20:54:10.905050Z",
      "decidedBy": "33333333-3333-3333-3333-333333333333",
      "modelVersion": "lr-v1-2026-12-30"
    },
    {
      "id": "2b18d5ed-713e-4741-a692-83f3abd53029",
      "transferId": "c2512156-67e6-4bee-a978-1bd78c488a70",
      "source": "RULES",
      "status": "OPEN",
      "score": null,
      "summary": "Held by the rules (amount 2500.00). Amount is above 2000.00: needs a review.",
      "createdAt": "2026-12-31T19:12:00.695345Z",
      "decidedAt": null,
      "decidedBy": null,
      "modelVersion": null
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 2,
  "totalPages": 1
}
```

- **Changed**: this endpoint used to return a plain list and default to `status=OPEN`. It now returns the page
  object above and defaults to all statuses. The frontend must read `content` and pass `status=OPEN` for the queue.
- New field `modelVersion` (null for rule cases). The same shape is returned by approve and reject.
- Rule cases have `score: null`: never show a score or a risk label for them.
- Bad parameters (unknown status, malformed date, `from` after `to`, negative page) answer 400.

## Analytics: `GET /api/review/analytics?days=30`

`days` is 1 to 365 (default 30): the last N days in UTC, today included. Cases are counted by the day they
were **created**, each case once.

```json
{
  "period": { "from": "2026-12-03", "to": "2027-01-01", "days": 30 },
  "cases": { "total": 12, "open": 3, "dismissed": 5, "confirmedFraud": 4, "rules": 4, "model": 8 },
  "decisions": {
    "decided": 9, "dismissed": 5, "confirmedFraud": 4,
    "confirmedShare": 0.4444, "averageMinutesToDecision": 37.5,
    "byAnalyst": [ { "analystId": "33333333-3333-3333-3333-333333333333", "dismissed": 5, "confirmedFraud": 4 } ]
  },
  "model": {
    "scoredCases": 8, "averageScore": 0.9312, "highRiskCases": 5,
    "highRiskThreshold": 0.95, "caseThreshold": 0.80
  },
  "scoring": {
    "transfersScored": 140, "flaggedAtCaseThreshold": 8,
    "histogram": [ { "from": 0.0, "to": 0.1, "count": 120 }, "... 10 bars, the last one includes 1.0" ]
  },
  "daily": [ { "date": "2026-12-03", "rules": 0, "model": 0 }, "... one entry per day, zeros included" ],
  "note": "Dismissed and confirmed fraud are analyst decisions, not verified labels. ..."
}
```

How to read it:
- **Detection is not decision.** `cases.rules` / `cases.model` say who raised a case. `decisions` says what
  analysts did. A dismissed case is *not* reported as a "false positive": it is one analyst's judgement, not ground truth.
- `averageScore`, `highRiskCases` and `scoredCases` use only MODEL cases (rule cases have no score). With no scored
  case `averageScore` is `null`. `confirmedShare` and `averageMinutesToDecision` are `null` while nothing is decided.
- `scoring.histogram` covers **all** transfers the model scored in the period (from the stored scores), not only
  the flagged ones, so it shows how the model behaves on ordinary traffic.

## Model: `GET /api/review/model`

Fetched from model-service (`GET /model`), so the numbers have one source: `app/model.json`, written by the trainer.

```json
{
  "modelVersion": "lr-v1-2026-12-30",
  "type": "logistic regression on standardised, log-compressed features",
  "features": ["amount", "amount_vs_user_avg", "..."],
  "metrics": {
    "train_transfers": 11343, "test_transfers": 4950, "train_fraud": 345, "test_fraud": 220,
    "roc_auc": 0.9488, "average_precision": 0.7412,
    "benchmark_gradient_boosting_roc_auc": 0.9766,
    "at_threshold": [
      { "threshold": 0.5, "flagged": 124, "caught": 112, "false_alarms": 12, "missed": 108, "precision": 0.903, "recall": 0.509 },
      { "threshold": 0.8, "flagged": 92, "caught": 90, "false_alarms": 2, "missed": 130, "precision": 0.978, "recall": 0.409 }
    ]
  },
  "trainedOn": "synthetic data (simulator in ml/trainer)",
  "evaluation": "offline, on a held-out synthetic test set"
}
```

- These are **offline** results on a held-out part of **synthetic** data. They are not live performance and not
  proof of real-world accuracy. Live accuracy is not computed from analyst decisions (those are not ground truth).
- Only metrics that the trainer actually computed are present (no F1 or PR curve). The confusion matrix at a
  threshold is `caught` (true positives), `false_alarms` (false positives), `missed` (false negatives); the
  number of true negatives is `test_transfers - flagged - missed`.
- 503 if model-service cannot answer. Scoring and the other two endpoints are not affected.

## Which frontend feature uses what

| Feature | Endpoint |
| --- | --- |
| Pending queue | `cases?status=OPEN` |
| Case history with filters (status, source, dates) and paging | `cases?...&page=&size=` |
| KPI cards, status chart, source split | `analytics` (`cases`) |
| Cases per day chart | `analytics` (`daily`) |
| Score histogram, average score, high-risk count | `analytics` (`scoring`, `model`) |
| Analyst activity and decision times | `analytics` (`decisions`) |
| Model panel with the "synthetic data" banner | `model` |

## Limitations

- The analytics are computed in memory from the cases of the period (fine for this project's volume; a busy
  system would aggregate in SQL).
- Days are UTC days.
- The analytics do not include the amount of a transfer (cases do not store it).
