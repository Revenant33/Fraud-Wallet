"""Makes a synthetic month of transfers, with known fraud, to train the model on.

We have no real banking data, so we invent it. The point is not realism to the cent: it is that
legitimate customers behave in ways that overlap with fraud (big purchases, new recipients,
popular shops), so the model has to combine several signals instead of learning one trick.

Fraud patterns (label 1):
  takeover  : a burst of 3-8 transfers in minutes to a fresh account, often at night, amounts well above usual
  drain     : one or two very large transfers to a fresh account
  mule      : one fresh account collects money from 5-12 different victims within a day
Legitimate behaviour (label 0): usual amounts, mostly known recipients, daytime, plus
  popular shops (many inbound senders), occasional big purchases, and quick bill-splitting pairs.

The features are computed with ml/reference_features.py, the very code that defines them in the
contract, so the training data uses exactly the numbers fraud-service will send.
"""
import random
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from reference_features import compute_features  # noqa: E402

START = datetime(2026, 10, 1, tzinfo=timezone.utc)
DAYS = 30


def iso(moment: datetime) -> str:
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


def daytime_hour(rng: random.Random) -> int:
    # mostly 8h-22h, a few early-morning or late-night legit transfers
    if rng.random() < 0.03:
        return rng.randint(0, 5)
    return rng.choice(list(range(8, 23)))


def at(day: float, hour: int, rng: random.Random) -> datetime:
    return START + timedelta(days=int(day), hours=hour, minutes=rng.randint(0, 59), seconds=rng.randint(0, 59))


def generate_transfers(seed: int = 7, users: int = 400, merchants: int = 15) -> list[dict]:
    rng = random.Random(seed)
    people = [f"u{i}" for i in range(users)]
    shops = people[:merchants]
    typical = {p: min(max(rng.lognormvariate(4.1, 0.7), 10.0), 400.0) for p in people}
    favourites = {p: rng.sample([q for q in people if q != p], rng.randint(3, 8)) for p in people}
    rate = {p: rng.uniform(0.5, 2.0) for p in people}  # legit transfers per day
    events: list[dict] = []

    def add(sender, recipient, amount, when, label):
        events.append({"sender": sender, "recipient": recipient,
                       "amount": round(max(amount, 1.0), 2), "timestamp": iso(when), "label": label})

    # ---- legitimate behaviour ----
    for p in people:
        for day in range(DAYS):
            for _ in range(_poisson(rng, rate[p])):
                when = at(day, daytime_hour(rng), rng)
                roll = rng.random()
                if roll < 0.25:
                    recipient = rng.choice([s for s in shops if s != p])
                elif roll < 0.85:
                    recipient = rng.choice(favourites[p])
                else:
                    recipient = rng.choice([q for q in people if q != p])  # a new recipient, still legit
                amount = typical[p] * rng.lognormvariate(0, 0.5)
                if rng.random() < 0.02:  # a big legitimate purchase
                    amount = typical[p] * rng.uniform(3, 8)
                    recipient = rng.choice([s for s in shops if s != p])
                add(p, recipient, amount, when, 0)
                if rng.random() < 0.03:  # splitting a bill: two quick transfers to friends
                    for friend in rng.sample(favourites[p], 2):
                        add(p, friend, typical[p] * rng.uniform(0.3, 1.2),
                            when + timedelta(minutes=rng.randint(1, 20)), 0)

    # ---- fraud ----
    mules = [f"m{i}" for i in range(40)]
    victims = people[merchants:]
    for _ in range(60):  # takeover bursts
        v, mule = rng.choice(victims), rng.choice(mules)
        hour = rng.randint(0, 5) if rng.random() < 0.6 else rng.randint(6, 23)
        when = at(rng.randint(0, DAYS - 1), hour, rng)
        for _ in range(rng.randint(3, 8)):
            add(v, mule, typical[v] * rng.uniform(2, 8), when, 1)
            when += timedelta(minutes=rng.randint(1, 8))
    for _ in range(50):  # drains
        v, mule = rng.choice(victims), rng.choice(mules)
        hour = rng.randint(0, 5) if rng.random() < 0.5 else rng.randint(6, 23)
        when = at(rng.randint(0, DAYS - 1), hour, rng)
        for _ in range(rng.randint(1, 2)):
            add(v, mule, typical[v] * rng.uniform(4, 20), when, 1)
            when += timedelta(minutes=rng.randint(2, 30))
    for _ in range(20):  # mule collections
        mule = rng.choice(mules)
        start = at(rng.randint(0, DAYS - 1), rng.randint(0, 23), rng)
        for v in rng.sample(victims, rng.randint(5, 12)):
            add(v, mule, typical[v] * rng.uniform(1, 3),
                start + timedelta(minutes=rng.randint(0, 24 * 60 - 1)), 1)
    return events


def _poisson(rng: random.Random, lam: float) -> int:
    # Knuth's algorithm; fine for small lambda
    limit, k, p = pow(2.718281828459045, -lam), 0, 1.0
    while True:
        p *= rng.random()
        if p <= limit:
            return k
        k += 1


def build_dataset(seed: int = 7) -> list[dict]:
    """Returns one row per transfer: its 9 features, its label, and its timestamp."""
    events = sorted(generate_transfers(seed), key=lambda e: (e["timestamp"], e["sender"], e["recipient"]))
    by_sender: dict[str, list[dict]] = {}
    by_recipient: dict[str, list[dict]] = {}
    rows = []
    for event in events:
        t = event["timestamp"]
        recent = []
        for h in reversed(by_recipient.get(event["recipient"], [])):  # newest first, stop after 24h
            if (datetime.fromisoformat(t.replace("Z", "+00:00"))
                    - datetime.fromisoformat(h["timestamp"].replace("Z", "+00:00"))) > timedelta(hours=24):
                break
            recent.append(h)
        history = by_sender.get(event["sender"], []) + recent  # all this sender's past + the recipient's last 24h
        features = compute_features(event, history)
        rows.append({**features, "label": event["label"], "timestamp": t})
        by_sender.setdefault(event["sender"], []).append(event)
        by_recipient.setdefault(event["recipient"], []).append(event)
    return rows


if __name__ == "__main__":
    data = build_dataset()
    fraud = sum(r["label"] for r in data)
    print(f"{len(data)} transfers, {fraud} fraudulent ({100 * fraud / len(data):.1f}%)")
