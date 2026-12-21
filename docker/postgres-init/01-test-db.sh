#!/bin/sh
# Separate database for the integration tests (`mvn test`), so tests never wipe demo data.
set -e
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -c "CREATE DATABASE mediq_test OWNER \"$POSTGRES_USER\";"
