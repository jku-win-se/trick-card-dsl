#!/usr/bin/env bash
set -euo pipefail

PORT="${PORT:-8765}"

echo "========================================================="
echo " Starting TrickCardDSL Zwanzigerrufen Web Game"
echo "========================================================="

if ! docker info >/dev/null 2>&1; then
    echo "[ERROR] Docker is not running. Please start Docker and retry." >&2
    exit 1
fi

mkdir -p saves

echo "[1/3] Building and starting container via Docker Compose..."
docker compose up -d --build

echo "[2/3] Waiting for game server to become ready at http://localhost:${PORT}/ ..."
READY=0
for _ in $(seq 1 30); do
    if curl -s -f "http://localhost:${PORT}/api/state" >/dev/null 2>&1; then
        READY=1
        break
    fi
    sleep 1
done

if [ "$READY" -ne 1 ]; then
    echo "[WARNING] Game server did not respond within 30 seconds." >&2
    echo "Check container logs with: docker compose logs zwanzigerrufen-game" >&2
    exit 1
fi

echo "[3/3] Game server is ready!"
URL="http://localhost:${PORT}"
echo "Opening ${URL} in your default browser..."

if command -v xdg-open >/dev/null 2>&1; then
    xdg-open "$URL" >/dev/null 2>&1 &
elif command -v open >/dev/null 2>&1; then
    open "$URL"
elif [ -n "${WSL_DISTRO_NAME:-}" ] && command -v wslview >/dev/null 2>&1; then
    wslview "$URL"
else
    echo "Please open ${URL} in your browser."
fi

echo "========================================================="
echo "Game is running at ${URL}"
echo "To stop the game, run: docker compose down"
echo "========================================================="
