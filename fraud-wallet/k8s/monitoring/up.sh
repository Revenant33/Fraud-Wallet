#!/bin/bash
# Installs monitoring in the cluster that KUBECONFIG points to. Safe to run again.
# The Grafana password is your KEYCLOAK_ADMIN_PASSWORD from .env (user: admin).
set -euo pipefail
cd "$(dirname "$0")"
NS=monitoring
apply() { kubectl apply -f -; }
cm() { local name="$1"; shift; kubectl -n $NS create configmap "$name" "$@" --dry-run=client -o yaml | apply; }
kubectl create namespace $NS --dry-run=client -o yaml | apply
PASSWORD="$(grep '^KEYCLOAK_ADMIN_PASSWORD=' ../../.env | cut -d= -f2- | tr -d '\r')"
kubectl -n $NS create secret generic grafana --from-literal=password="$PASSWORD" --dry-run=client -o yaml | apply
cm prometheus --from-file=prometheus.yml --from-file=alerts.yml
cm alertmanager --from-file=alertmanager.yml
cm alloy --from-file=config.alloy=alloy.config
cm grafana-datasources --from-file=datasources.yaml
cm grafana-providers --from-file=dashboards.yaml
cm grafana-dashboards --from-file=fraud-wallet.json
kubectl -n $NS apply -f stack.yaml
# Reload the configuration after a change.
kubectl -n $NS rollout restart deployment prometheus alertmanager alloy grafana
kubectl -n $NS get pods
