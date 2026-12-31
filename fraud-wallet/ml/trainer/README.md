# ml/trainer: how the fraud model is made

1. `simulate.py` invents 30 days of transfers for 400 customers, with legitimate habits and three fraud patterns,
   and computes the 9 contract features with `ml/reference_features.py`.
2. `train.py` trains a logistic regression on the first 3 weeks, tests it on the last week, and writes
   `ml/model-service/app/model.json` and `docs/ml/MODEL_CARD.md`.
3. `test_trainer.py` checks that the plain-Python scoring in model-service gives the same probabilities as scikit-learn.

```bash
cd ml/trainer
python -m venv .venv && source .venv/Scripts/activate      # Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
python train.py                  # prints the metrics, rewrites model.json and the model card
python -m pytest -q test_trainer.py
```

After retraining: run the model-service tests, rebuild the image (`docker compose up -d --build model-service`),
and commit `model.json` and the model card together.

The data is simulated (we have no real banking data). To change the fraud patterns or the shops, edit `simulate.py`.
The feature definitions are NOT changed here: they belong to `docs/ml/CONTRACT.md`.
