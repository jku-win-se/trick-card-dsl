@echo off
setlocal enabledelayedexpansion

if "%PORT%"=="" (
    set PORT=8765
)

echo =========================================================
echo  Starting TrickCardDSL Zwanzigerrufen Web Game
echo =========================================================

docker info >nul 2>&1
if %errorlevel% neq 0 (
    echo [ERROR] Docker is not running. Please start Docker Desktop and retry.
    exit /b 1
)

if not exist saves mkdir saves

echo [1/3] Building and starting container via Docker Compose...
docker compose up -d --build
if %errorlevel% neq 0 (
    echo [ERROR] Failed to start container.
    exit /b %errorlevel%
)

echo [2/3] Waiting for game server to become ready at http://localhost:%PORT%/ ...
set RETRIES=30
:poll
curl -s -f http://localhost:%PORT%/api/state >nul 2>&1
if %errorlevel% equ 0 (
    goto ready
)
powershell -NoProfile -Command "Start-Sleep -Seconds 1" >nul 2>&1
set /a RETRIES-=1
if %RETRIES% gtr 0 (
    goto poll
)

echo [WARNING] Game server did not respond within 30 seconds.
echo Check container logs with: docker compose logs zwanzigerrufen-game
exit /b 1

:ready
echo [3/3] Game server is ready!
echo Opening http://localhost:%PORT% in your default browser...
start http://localhost:%PORT%
echo =========================================================
echo Game is running at http://localhost:%PORT%
echo To stop the game, run: docker compose down
echo =========================================================
