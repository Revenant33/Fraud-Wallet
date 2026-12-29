#!/bin/bash
# One command for the whole cloud environment.
# Usage: bash infra/env.sh up | destroy | recreate
set -euo pipefail
ACTION="${1:?usage: env.sh up|destroy|recreate}"
case "$ACTION" in up|destroy|recreate) ;; *) echo "unknown action: $ACTION"; exit 1 ;; esac
cd "$(dirname "$0")/.."   # the fraud-wallet folder
export MSYS_NO_PATHCONV=1  # stop Git Bash rewriting Linux paths

LOCATION=germanywestcentral
STATE_RG=fraudwallet-state
export ARM_SUBSCRIPTION_ID="$(az account show --query id -o tsv | tr -d '\r')"
STATE_ACCOUNT="fwstate$(echo "$ARM_SUBSCRIPTION_ID" | tr -d '-' | cut -c1-12)"
WORK="$(cygpath -m "$PWD/infra" 2>/dev/null || echo "$PWD/infra")"
ansible_box() { docker run --rm -v "$WORK:/work" -w /work fw-ansible "$@"; }

echo "==> Tools and SSH key"
docker build -q -t fw-ansible infra/ansible
mkdir -p infra/.keys
[ -f infra/.keys/id_rsa ] || ansible_box ssh-keygen -q -t rsa -b 4096 -N "" -f .keys/id_rsa

echo "==> Remote state storage (created once, kept when the environment is destroyed)"
for p in Microsoft.Storage Microsoft.Network Microsoft.Compute; do
  az provider register --namespace "$p" --wait
done
az group create -n "$STATE_RG" -l "$LOCATION" -o none
az storage account create -n "$STATE_ACCOUNT" -g "$STATE_RG" -l "$LOCATION" \
  --sku Standard_LRS --min-tls-version TLS1_2 --allow-blob-public-access false -o none
az storage container create -n tfstate --account-name "$STATE_ACCOUNT" -o none

export TF_VAR_admin_ip="$(curl -fsS https://api.ipify.org)"
export TF_VAR_ssh_public_key="$(cat infra/.keys/id_rsa.pub | tr -d '\r')"
terraform -chdir=infra/terraform init -reconfigure -input=false \
  -backend-config="resource_group_name=$STATE_RG" \
  -backend-config="storage_account_name=$STATE_ACCOUNT" \
  -backend-config="container_name=tfstate" \
  -backend-config="key=fraudwallet.tfstate"

if [ "$ACTION" != up ]; then
  echo "==> Destroying the environment"
  terraform -chdir=infra/terraform destroy -auto-approve -input=false
  rm -f infra/.keys/kubeconfig
  [ "$ACTION" = destroy ] && exit 0
fi

echo "==> Terraform: network, VM, disk"
terraform -chdir=infra/terraform apply -auto-approve -input=false
IP="$(terraform -chdir=infra/terraform output -raw public_ip)"

echo "==> Ansible: configure the VM and install Kubernetes"
ansible_box sh -c "cp .keys/id_rsa /tmp/key && chmod 600 /tmp/key && \
  ANSIBLE_HOST_KEY_CHECKING=False ansible-playbook -i '$IP,' -u azureuser \
  --private-key /tmp/key ansible/playbook.yml"

echo "==> Deploy the application"
export KUBECONFIG="$(cygpath -w "$PWD/infra/.keys/kubeconfig" 2>/dev/null || echo "$PWD/infra/.keys/kubeconfig")"
bash k8s/up.sh staging
bash k8s/up.sh prod
bash k8s/monitoring/up.sh
echo "==> Done. VM address: $IP"
