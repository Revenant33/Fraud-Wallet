import json
import math
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from app.scoring import FEATURES, load_model, predict, transform  # noqa: E402

MODEL = load_model(ROOT / "app" / "model.json")
CASES = {c["name"]: c["expected"] for c in
         json.loads((ROOT.parent / "tests" / "feature_vectors.json").read_text())["cases"]}


def test_model_file_matches_the_feature_list():
    for key in ("mean", "scale", "coef"):
        assert len(MODEL[key]) == len(FEATURES)
    assert MODEL["modelVersion"].startswith("lr-v1-")


def test_score_is_the_sigmoid_of_the_weighted_sum():
    f = CASES["velocity_burst"]
    x = transform(f)
    logit = MODEL["intercept"] + sum(
        w * (v - m) / s for w, v, m, s in zip(MODEL["coef"], x, MODEL["mean"], MODEL["scale"]))
    score, _ = predict(MODEL, f)
    assert score == round(1 / (1 + math.exp(-logit)), 4)


def test_a_velocity_burst_is_flagged_and_a_regular_transfer_is_not():
    assert predict(MODEL, CASES["velocity_burst"])[0] >= 0.8
    assert predict(MODEL, CASES["regular_recipient"])[0] < 0.2


def test_a_normal_transfer_has_no_reasons_and_a_burst_names_velocity():
    assert predict(MODEL, CASES["regular_recipient"])[1] == []
    reasons = predict(MODEL, CASES["velocity_burst"])[1]
    assert 1 <= len(reasons) <= 3
    assert "tx_count_1h" in [r["feature"] for r in reasons]
    assert all(r["impact"] > 0 for r in reasons)


def test_an_unknown_feature_list_is_refused(tmp_path):
    bad = dict(MODEL, features=["amount"])
    path = tmp_path / "model.json"
    path.write_text(json.dumps(bad))
    try:
        load_model(path)
    except ValueError:
        return
    raise AssertionError("expected ValueError")
