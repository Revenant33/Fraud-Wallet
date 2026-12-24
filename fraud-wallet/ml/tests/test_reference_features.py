"""Checks that reference_features.py reproduces the shared test vectors."""
import json
import pathlib
import sys

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from reference_features import compute_features  # noqa: E402

VECTORS = json.loads((HERE / "feature_vectors.json").read_text())


def test_reference_matches_every_vector():
    for case in VECTORS["cases"]:
        assert compute_features(case["current"], case["history"]) == case["expected"], case["name"]
