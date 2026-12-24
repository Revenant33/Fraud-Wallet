"""Reference implementation of the v1 features (see docs/ml/CONTRACT.md).

This file is the executable definition. The simulator/training code and the Java code in
fraud-service must give exactly the same numbers as this on ml/tests/feature_vectors.json.
"""
from datetime import datetime, timedelta, timezone

AVG_WINDOW = 20  # the user's average uses their last 20 earlier transfers

FEATURE_NAMES = [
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


def parse_ts(text: str) -> datetime:
    return datetime.fromisoformat(text.replace("Z", "+00:00")).astimezone(timezone.utc)


def compute_features(current: dict, history: list[dict]) -> dict:
    """current: {sender, recipient, amount, timestamp}; history: earlier completed transfers
    (same keys), in any order. Only transfers strictly before current.timestamp count."""
    t = parse_ts(current["timestamp"])
    past = [h for h in history if parse_ts(h["timestamp"]) < t]
    mine = sorted((h for h in past if h["sender"] == current["sender"]),
                  key=lambda h: parse_ts(h["timestamp"]))

    last_n = mine[-AVG_WINDOW:]
    if last_n:
        average = sum(h["amount"] for h in last_n) / len(last_n)
        vs_avg = current["amount"] / average if average > 0 else 1.0
    else:
        vs_avg = 1.0

    in_1h = [h for h in mine if parse_ts(h["timestamp"]) >= t - timedelta(hours=1)]
    in_24h = [h for h in mine if parse_ts(h["timestamp"]) >= t - timedelta(hours=24)]
    inbound = {h["sender"] for h in past
               if h["recipient"] == current["recipient"]
               and parse_ts(h["timestamp"]) >= t - timedelta(hours=24)}

    return {
        "amount": float(current["amount"]),
        "amount_vs_user_avg": round(vs_avg, 4),
        "tx_count_1h": len(in_1h),
        "tx_count_24h": len(in_24h),
        "amount_sum_24h": round(float(sum(h["amount"] for h in in_24h)), 2),
        "is_new_recipient": 0 if any(h["recipient"] == current["recipient"] for h in mine) else 1,
        "is_first_transfer": 0 if mine else 1,
        "hour_of_day": t.hour,
        "recipient_inbound_count_24h": len(inbound),
    }
