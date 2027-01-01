"""model-service: scores a transfer from its 9 features (contract: docs/ml/CONTRACT.md).

The model is the logistic regression stored in app/model.json (made by ml/trainer/train.py).
To use another model file, set MODEL_PATH. The endpoints and JSON shapes never change.
"""
import os
from pathlib import Path

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, ConfigDict, Field

from app.scoring import load_model, predict

MODEL_PATH = Path(os.environ.get("MODEL_PATH", Path(__file__).with_name("model.json")))
MODEL = load_model(MODEL_PATH)  # fails at startup if the file is missing or inconsistent
MODEL_VERSION = MODEL["modelVersion"]

app = FastAPI(title="model-service", docs_url=None, redoc_url=None, openapi_url=None)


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


@app.get("/model")
def model_info():
    """What the model is and how it did in OFFLINE evaluation. No weights are exposed.

    The numbers come from the trainer (ml/trainer/train.py) and describe a held-out part of the
    SYNTHETIC data. They are not live results and not real-world performance.
    """
    return {
        "modelVersion": MODEL_VERSION,
        "type": MODEL.get("type", ""),
        "features": MODEL["features"],
        "metrics": MODEL.get("metrics", {}),
        "trainedOn": "synthetic data (simulator in ml/trainer)",
        "evaluation": "offline, on a held-out synthetic test set",
    }


@app.post("/score")
def score(request: ScoreRequest):
    if request.schemaVersion != 1:
        raise HTTPException(status_code=400, detail="unsupported schemaVersion")
    value, reasons = predict(MODEL, request.features.model_dump())
    return {"score": value, "modelVersion": MODEL_VERSION, "reasons": reasons}
