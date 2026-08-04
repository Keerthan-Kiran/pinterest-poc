#!/usr/bin/env bash
# Loads .env into the environment and starts the POC backend.
#
# Spring Boot does not read .env files on its own, and this POC deliberately adds no dependency the
# main BloomSocial backend does not already have — so the loading happens here instead.
#
#   ./run.sh

set -euo pipefail
cd "$(dirname "$0")"

PORT="${SERVER_PORT:-8081}"

# A backend left running from a previous session is the usual reason a rebuild fails: Maven cannot
# overwrite target/classes while a JVM holds it, and the new instance cannot bind the port.
if command -v lsof >/dev/null 2>&1; then
  if lsof -iTCP:"$PORT" -sTCP:LISTEN -t >/dev/null 2>&1; then
    echo "Port $PORT is already in use by PID(s): $(lsof -iTCP:"$PORT" -sTCP:LISTEN -t | tr '\n' ' ')" >&2
    echo "Stop it first, then re-run." >&2
    exit 1
  fi
fi

if [ -f .env ]; then
  # set -a exports everything assigned while it is on, which is what turns .env into environment.
  set -a
  # shellcheck disable=SC1091
  . ./.env
  set +a
  echo "Loaded .env"
else
  echo "No .env found — copy .env.example to .env and add your Pinterest credentials."
fi

if [ -z "${PINTEREST_CLIENT_ID:-}" ] || [ -z "${PINTEREST_CLIENT_SECRET:-}" ]; then
  # Not fatal: the app starts unconfigured on purpose so the UI can say so rather than fail to load.
  echo "PINTEREST_CLIENT_ID / PINTEREST_CLIENT_SECRET are not set — the connect flow will return 503."
fi

exec mvn spring-boot:run
