#!/bin/sh
set -eu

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

echo "[entrypoint] Starting Spring Boot backend on port ${BACKEND_PORT:-8085}..."
java ${JAVA_OPTS:--Xmx512m} -jar /app/backend.jar &
BACKEND_PID=$!

echo "[entrypoint] Starting Node.js frontend on port ${PORT:-3000}..."
(cd /app/frontend && exec node server.js) &
FRONTEND_PID=$!

while kill -0 "$BACKEND_PID" 2>/dev/null && kill -0 "$FRONTEND_PID" 2>/dev/null; do
  sleep 2
done

echo "[entrypoint] A service process exited unexpectedly; shutting down..."
cleanup
exit 1
