import json
import pathlib
import sys

from fastapi.testclient import TestClient

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from app.main import app  # noqa: E402

client = TestClient(app)
VECTORS = json.loads((ROOT.parent / "tests" / "feature_vectors.json").read_text())


def body(features):
    return {"schemaVersion": 1, "features": features}


def test_health():
    assert client.get("/health").json()["status"] == "UP"


def test_every_shared_test_vector_is_accepted_and_scored_between_0_and_1():
    for case in VECTORS["cases"]:
        response = client.post("/score", json=body(case["expected"]))
        assert response.status_code == 200, case["name"]
        result = response.json()
        assert 0 <= result["score"] <= 1
        assert result["modelVersion"]


def test_a_burst_scores_higher_than_a_normal_transfer():
    cases = {c["name"]: c["expected"] for c in VECTORS["cases"]}
    normal = client.post("/score", json=body(cases["regular_recipient"])).json()["score"]
    burst = client.post("/score", json=body(cases["velocity_burst"])).json()["score"]
    assert burst > normal


def test_reasons_are_sorted_and_name_real_features():
    burst = {c["name"]: c["expected"] for c in VECTORS["cases"]}["velocity_burst"]
    reasons = client.post("/score", json=body(burst)).json()["reasons"]
    impacts = [r["impact"] for r in reasons]
    assert impacts == sorted(impacts, reverse=True)
    assert all(r["feature"] in burst for r in reasons)


def test_missing_unknown_or_invalid_features_are_refused():
    good = VECTORS["cases"][0]["expected"]
    missing = {k: v for k, v in good.items() if k != "amount"}
    assert client.post("/score", json=body(missing)).status_code == 422
    assert client.post("/score", json=body({**good, "surprise": 1})).status_code == 422
    assert client.post("/score", json=body({**good, "hour_of_day": 99})).status_code == 422


def test_unsupported_schema_version_is_refused():
    good = VECTORS["cases"][0]["expected"]
    response = client.post("/score", json={"schemaVersion": 2, "features": good})
    assert response.status_code == 400


def test_model_info_gives_offline_metrics_and_no_weights():
    info = client.get("/model").json()
    assert info["modelVersion"] == client.get("/health").json()["modelVersion"]
    assert "synthetic" in info["trainedOn"]
    assert 0 < info["metrics"]["roc_auc"] <= 1
    assert info["metrics"]["at_threshold"]
    assert "coef" not in info and "coef" not in info["metrics"]
    assert "intercept" not in info
