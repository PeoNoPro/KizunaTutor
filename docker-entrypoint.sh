#!/usr/bin/env bash
set -euo pipefail

BACKEND_PORT="${BACKEND_PORT:-8085}"
BACKEND_PID=""
FRONTEND_PID=""

cleanup() {
  if [ -n "$FRONTEND_PID" ] && kill -0 "$FRONTEND_PID" 2>/dev/null; then
    kill -TERM "$FRONTEND_PID" 2>/dev/null || true
  fi
  if [ -n "$BACKEND_PID" ] && kill -0 "$BACKEND_PID" 2>/dev/null; then
    kill -TERM "$BACKEND_PID" 2>/dev/null || true
  fi
  wait 2>/dev/null || true
}

on_signal() {
  cleanup
  exit 0
}

trap on_signal TERM INT

echo "[entrypoint] Starting Spring Boot backend on port ${BACKEND_PORT}..."
java ${JAVA_OPTS:--Xmx512m} -jar /app/backend.jar &
BACKEND_PID=$!

echo "[entrypoint] Waiting for backend on 127.0.0.1:${BACKEND_PORT}..."
until (echo > "/dev/tcp/127.0.0.1/${BACKEND_PORT}") 2>/dev/null; do
  if ! kill -0 "$BACKEND_PID" 2>/dev/null; then
    echo "[entrypoint] Backend exited during startup."
    wait "$BACKEND_PID" || true
    exit 1
  fi
  sleep 1
done

echo "[entrypoint] Backend is ready. Starting Node.js frontend on port ${PORT:-3000}..."
(cd /app/frontend && exec node server.js) &
FRONTEND_PID=$!

set +e
wait -n "$BACKEND_PID" "$FRONTEND_PID"
EXIT_CODE=$?
set -e

echo "[entrypoint] A service process exited (code ${EXIT_CODE}); shutting down..."
cleanup
exit "${EXIT_CODE:-1}"
