# model-service (stub)

A stand-in for the real model service. Same endpoints and JSON as `docs/ml/CONTRACT.md`, but the score comes from a
hand-written formula, so fraud-service can be built and tested before a trained model exists.

When the real model is ready, replace `app/main.py` (load the ONNX model, compute real scores and reasons). Keep the
endpoints, the strict input checks and the JSON shapes. `modelVersion` must change (the stub reports `stub-0`).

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
