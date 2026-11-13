#!/bin/bash
# Runs once, the first time the PostgreSQL volume is empty.
# Creates one database and one role per service, so a compromised service
# can only reach its own data (least privilege).
set -euo pipefail

create_service_db() {
  local db="$1" role="$2" password="$3"

  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres <<-EOSQL
    CREATE ROLE ${role} LOGIN PASSWORD '${password}';
    CREATE DATABASE ${db} OWNER ${role};
    REVOKE ALL ON DATABASE ${db} FROM PUBLIC;
    GRANT ALL PRIVILEGES ON DATABASE ${db} TO ${role};
EOSQL

  echo "created database ${db} owned by role ${role}"
}

create_service_db account_db      account_svc      "$ACCOUNT_DB_PASSWORD"
create_service_db transaction_db  transaction_svc  "$TRANSACTION_DB_PASSWORD"
create_service_db fraud_db        fraud_svc        "$FRAUD_DB_PASSWORD"
create_service_db notification_db notification_svc "$NOTIFICATION_DB_PASSWORD"
