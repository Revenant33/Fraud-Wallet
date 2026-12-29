#!/bin/bash
# Creates or updates one environment. Usage: bash k8s/up.sh dev|staging|prod
# Safe to run again: it only changes what differs.
set -euo pipefail
ENV="${1:?usage: up.sh dev|staging|prod}"
case "$ENV" in dev|staging|prod) ;; *) echo "unknown environment: $ENV"; exit 1 ;; esac
cd "$(dirname "$0")/.."   # the fraud-wallet folder
[ -f .env ] || { echo ".env is missing (copy .env.example)"; exit 1; }

kubectl create namespace "$ENV" --dry-run=client -o yaml | kubectl apply -f -
# Secrets come from your local .env and go straight into the cluster, never into git.
kubectl -n "$ENV" create secret generic app-secrets --from-env-file=.env \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl -n "$ENV" create configmap postgres-init --from-file=infra/postgres/init \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl -n "$ENV" create configmap keycloak-realm --from-file=infra/keycloak/realm-fraud-wallet.json \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -k "k8s/overlays/$ENV"
kubectl -n "$ENV" get pods
