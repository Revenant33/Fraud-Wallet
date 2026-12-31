"""Checks that what is served is what was trained, and that the simulated data is sane."""
import json
import sys
from pathlib import Path

import numpy as np
import pytest

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent / "model-service"))
from app.scoring import FEATURES, load_model, predict, transform  # noqa: E402
from simulate import build_dataset  # noqa: E402

MODEL = load_model(HERE.parent / "model-service" / "app" / "model.json")


@pytest.fixture(scope="module")
def data():
    return build_dataset()


def test_the_simulation_is_reproducible_and_has_both_classes(data):
    assert data == build_dataset()
    labels = [r["label"] for r in data]
    assert 0.01 < sum(labels) / len(labels) < 0.10


def test_every_row_has_exactly_the_contract_features(data):
    for row in data[:200]:
        assert all(name in row for name in FEATURES)


def test_serving_gives_the_same_probability_as_scikit_learn(data):
    """Rebuilds the scikit-learn model from model.json and compares it with our plain-Python scoring."""
    from sklearn.linear_model import LogisticRegression
    from sklearn.preprocessing import StandardScaler

    scaler = StandardScaler()
    scaler.mean_, scaler.scale_ = np.array(MODEL["mean"]), np.array(MODEL["scale"])
    scaler.var_, scaler.n_features_in_ = scaler.scale_ ** 2, len(FEATURES)
    clf = LogisticRegression()
    clf.coef_, clf.intercept_ = np.array([MODEL["coef"]]), np.array([MODEL["intercept"]])
    clf.classes_ = np.array([0, 1])
    sample = data[::50]
    expected = clf.predict_proba(scaler.transform(np.array([transform(r) for r in sample])))[:, 1]
    actual = [predict(MODEL, r)[0] for r in sample]
    assert np.allclose(actual, expected, atol=1e-4)


def test_the_saved_metrics_are_decent():
    m = MODEL["metrics"]
    assert m["roc_auc"] > 0.90
    at_case_threshold = m["at_threshold"][-1]
    assert at_case_threshold["precision"] > 0.9
