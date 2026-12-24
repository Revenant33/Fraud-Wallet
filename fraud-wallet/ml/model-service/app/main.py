"""STUB model-service.

Same contract as the real one (docs/ml/CONTRACT.md) but the "model" is a hand-written formula.
It lets fraud-service be built and tested before the real model exists. The real service
replaces this file; the endpoints and JSON shapes must not change.
"""
from fastapi import FastAPI
from pydantic import BaseModel, ConfigDict, Field

MODEL_VERSION = "stub-0"

app = FastAPI(title="model-service (stub)", docs_url=None, redoc_url=None, openapi_url=None)


class Features(BaseModel):
    model_config = ConfigDict(extra="forbid")  # an unknown or misspelled feature is an error

    amount: float = Field(ge=0)
    amount_vs_user_avg: float = Field(ge=0)
    tx_count_1h: int = Field(ge=0)
    tx_count_24h: int = Field(ge=0)
    amount_sum_24h: float = Field(ge=0)
    is_new_recipient: int = Field(ge=0, le=1)
    is_first_transfer: int = Field(ge=0, le=1)
    hour_of_day: int = Field(ge=0, le=23)
    recipient_inbound_count_24h: int = Field(ge=0)


class ScoreRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    schemaVersion: int
    features: Features


@app.get("/health")
def health():
    return {"status": "UP", "modelVersion": MODEL_VERSION}


@app.post("/score")
def score(request: ScoreRequest):
    if request.schemaVersion != 1:
        from fastapi import HTTPException
        raise HTTPException(status_code=400, detail="unsupported schemaVersion")
    f = request.features

    # Each piece is a contribution between 0 and its weight; the score is their sum, capped at 1.
    parts = {
        "tx_count_1h": min(f.tx_count_1h / 5, 1) * 0.30,
        "amount_vs_user_avg": min(max(f.amount_vs_user_avg - 1, 0) / 9, 1) * 0.30,
        "is_new_recipient": f.is_new_recipient * 0.15,
        "recipient_inbound_count_24h": min(f.recipient_inbound_count_24h / 5, 1) * 0.15,
        "hour_of_day": (0.10 if f.hour_of_day < 6 else 0.0),
    }
    total = round(min(sum(parts.values()), 1.0), 4)
    reasons = [{"feature": name, "impact": round(value, 4)}
               for name, value in sorted(parts.items(), key=lambda kv: kv[1], reverse=True)
               if value > 0][:3]
    return {"score": total, "modelVersion": MODEL_VERSION, "reasons": reasons}
