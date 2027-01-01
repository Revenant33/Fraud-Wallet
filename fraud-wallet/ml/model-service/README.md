# model-service

Scores a transfer from its 9 features. Same endpoints and JSON as `docs/ml/CONTRACT.md`.

The model is a logistic regression trained by `ml/trainer/train.py`. Its numbers are in `app/model.json`
and `app/scoring.py` computes the score in plain Python (no scikit-learn or numpy in this image).
See `docs/ml/MODEL_CARD.md` for data, results and limits. `modelVersion` (for example `lr-v1-2026-12-30`)
comes from `model.json`.

Endpoints: `GET /health`, `POST /score`, and `GET /model` (the model's version and its offline evaluation metrics, no weights; the analyst dashboard shows them).

Run the tests (no Docker needed):

```bash
cd ml/model-service
python -m venv .venv && source .venv/bin/activate      # Windows Git Bash: source .venv/Scripts/activate
pip install -r requirements-dev.txt
python -m pytest -q tests ../tests
```

Run it alone:

```bash
uvicorn app.main:app --port 8000
curl -s localhost:8000/health
```

To use another model file: set `MODEL_PATH`. To retrain: see `ml/trainer/README.md`.
