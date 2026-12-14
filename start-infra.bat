@echo off
setlocal
cd /d "%~dp0"

REM ===========================================================================
REM  Start infrastructure only (no backend / frontend windows).
REM
REM  Use this when debugging the backend inside IDEA: containers come up, then
REM  you just hit Run in the IDE, and port 8080 stays free for the IDE.
REM ===========================================================================

echo ========================================
echo  Learning System - infrastructure only
echo ========================================
echo  mysql 3306 / redis 6379 / rabbitmq 5672
echo  kafka 9092 (KRaft, learning.event)
echo  neo4j 7687 / qdrant 6333 / rustfs 9000 / tusd 1080
echo ========================================
echo.

where docker >nul 2>nul
if errorlevel 1 (
  echo [ERROR] docker not found. Start Docker Desktop first.
  pause
  exit /b 1
)

docker compose -f docker\docker-compose.yml up -d mysql redis rabbitmq kafka neo4j qdrant rustfs tusd
if errorlevel 1 (
  echo [ERROR] docker compose failed.
  pause
  exit /b 1
)

echo.
echo Waiting for 3306 / 6379 / 9092 / 9000 / 1080 ...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\wait-ports.ps1" -Ports 3306,6379,9092,9000,1080

echo.
echo ========================================
echo  Infrastructure ready. Now run LearningApplication in IDEA.
echo    backend : http://localhost:8080
echo    logs UI : http://localhost:5173/logs   (frontend: npm run dev)
echo.
echo  Stop everything : docker compose -f docker\docker-compose.yml stop
echo ========================================
pause
endlocal
