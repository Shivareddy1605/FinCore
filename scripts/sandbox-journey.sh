#!/usr/bin/env bash
# Disposable Docker PostgreSQL, a local Java process and no real provider calls.
set -eu
cd "$(dirname "$0")/.."
for tool in docker psql node openssl java; do command -v "$tool" >/dev/null; done
sh mvnw -B -DskipTests package
export DB_USERNAME=fincore DB_PASSWORD="$(openssl rand -hex 24)" JWT_SECRET="$(openssl rand -base64 32)"
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:55435/fincore_sandbox
export SPRING_FLYWAY_URL="$SPRING_DATASOURCE_URL" SPRING_FLYWAY_USER=fincore SPRING_FLYWAY_PASSWORD="$DB_PASSWORD"
export SPRING_PROFILES_ACTIVE=demo SERVER_ADDRESS=127.0.0.1 SERVER_PORT=8085
export FINCORE_PILOT_LIMIT=100 TEST_EMPTY_DATABASE=yes FINCORE_PRIVATE_PROXY=true
export FINCORE_REGISTRATION=invite FINCORE_INVITED=7000000001,7000000002
export FINCORE_LOCAL_MAILBOX="$(mktemp -d)"
export POSTGRES_PASSWORD="$DB_PASSWORD"
db=""
api=""
cleanup(){
  if [ -n "$api" ]; then kill "$api" 2>/dev/null || true; fi
  if [ -n "$db" ]; then docker rm -fv "$db" >/dev/null || true; fi
  rm -rf -- "$FINCORE_LOCAL_MAILBOX"
}
trap cleanup EXIT
db=$(docker run -d --rm -p 127.0.0.1:55435:5432 -e POSTGRES_USER=fincore -e POSTGRES_DB=fincore_sandbox -e POSTGRES_PASSWORD postgres:18)
for i in $(seq 1 60); do docker exec "$db" pg_isready -h 127.0.0.1 -U fincore -d fincore_sandbox && break; sleep 1; done
if curl --noproxy '*' -s -o /dev/null http://127.0.0.1:8085/api/health; then echo "Port 8085 busy"; exit 1; fi
java -jar target/fincore-api-*.jar &
api=$!
for i in $(seq 1 180); do
  kill -0 "$api" || exit 1
  if curl --noproxy '*' -fs http://127.0.0.1:8085/api/health; then node scripts/sandbox-journey.mjs; exit; fi
  sleep 1
done
exit 1
