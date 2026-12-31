"""The model's maths, in plain Python (no numpy, no scikit-learn at serving time).

The model is a logistic regression. Training (ml/trainer/train.py) writes its numbers to
app/model.json; this file turns the 9 contract features into a score using those numbers.
The trainer imports `transform` from here, so training and serving can never disagree on how a
feature is prepared (a classic source of silent bugs).
"""
import json
import math
from pathlib import Path

# Order matters: model.json stores one number per entry, in this order. Names are the contract's.
FEATURES = [
    "amount",
    "amount_vs_user_avg",
    "tx_count_1h",
    "tx_count_24h",
    "amount_sum_24h",
    "is_new_recipient",
    "is_first_transfer",
    "hour_of_day",
    "recipient_inbound_count_24h",
]

NIGHT_BEFORE_HOUR = 6  # hours 0..5 (UTC) count as night
MIN_SCORE_FOR_REASONS = 0.20  # below this the transfer looks normal: there is nothing to explain
MIN_IMPACT = 0.5  # a feature must push the score up clearly to be named


def transform(f: dict) -> list[float]:
    """Prepare the raw features for the model. One output per feature, same order as FEATURES.

    Counts and amounts are very skewed (most transfers are small, a few are huge), so they are
    compressed with log. The hour becomes a night flag, because 3 am is not "closer" to 4 am than
    to 11 pm in any useful way for a straight-line model.
    """
    return [
        math.log1p(f["amount"]),
        math.log(max(f["amount_vs_user_avg"], 0.01)),
        math.log1p(f["tx_count_1h"]),
        math.log1p(f["tx_count_24h"]),
        math.log1p(f["amount_sum_24h"]),
        float(f["is_new_recipient"]),
        float(f["is_first_transfer"]),
        1.0 if f["hour_of_day"] < NIGHT_BEFORE_HOUR else 0.0,
        math.log1p(f["recipient_inbound_count_24h"]),
    ]


def load_model(path) -> dict:
    model = json.loads(Path(path).read_text())
    if model["features"] != FEATURES:
        raise ValueError("model.json was trained on a different feature list than this code")
    return model


def predict(model: dict, f: dict) -> tuple[float, list[dict]]:
    """Returns (score between 0 and 1, up to 3 reasons, largest first).

    contribution_i = weight_i * (value_i - typical_value_i) / spread_i
    The score is sigmoid(intercept + sum of contributions). A reason is a feature that clearly pushed
    this transfer above a typical one (see MIN_IMPACT), listed only when the score is not low.
    """
    x = transform(f)
    contributions = [
        w * (value - mean) / scale
        for w, value, mean, scale in zip(model["coef"], x, model["mean"], model["scale"])
    ]
    logit = model["intercept"] + sum(contributions)
    score = 1.0 / (1.0 + math.exp(-logit))
    reasons = []
    if score >= MIN_SCORE_FOR_REASONS:
        # Only features whose weight is positive can be a reason: "this value is high and high means
        # suspicious". A feature with a negative weight (e.g. popular shops receive from many senders,
        # which is normal) would otherwise show up for the opposite, misleading, reason.
        ranked = sorted(zip(FEATURES, model["coef"], contributions), key=lambda t: t[2], reverse=True)
        reasons = [{"feature": name, "impact": round(c, 4)}
                   for name, weight, c in ranked if weight > 0 and c >= MIN_IMPACT][:3]
    return round(score, 4), reasons
