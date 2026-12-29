#!/bin/bash
# Deploys one image version to one environment. Usage: bash k8s/deploy.sh staging|prod <tag>
set -euo pipefail
ENV="$1"; TAG="$2"
cd "$(dirname "$0")/.."
# Point the overlay at the requested version (only in this copy, nothing is committed).
sed -i "s/newTag: .*/newTag: $TAG/" "k8s/overlays/$ENV/kustomization.yaml"
kubectl apply -k "k8s/overlays/$ENV"
for d in account-service transaction-service fraud-service model-service api-gateway; do
  kubectl -n "$ENV" rollout status "deployment/$d" --timeout=600s
done
