@echo off
setlocal
cd /d "%~dp0"

REM ===========================================================================
REM  Learning Multi-Agent System - one-click start (infra + backend + frontend)
REM
REM  Difference from start-infra.bat:
REM    this one also opens backend/frontend windows; good for "just run it".
REM    When debugging the backend inside IDEA, use start-infra.bat instead so
REM    port 8080 is not taken by a script-started JVM.
REM
REM  Requires: Docker Desktop, JDK 21, Maven, Node 20+
REM ===========================================================================

echo ========================================
echo  Learning System - start everything
echo ========================================
echo  infra    : mysql redis rabbitmq neo4j qdrant rustfs tusd
echo  backend  : http://localhost:8080
echo  frontend : http://localhost:5173
echo  logs UI  : http://localhost:5173/logs
echo ========================================
echo.

REM Node.js install dir is not always on PATH
if exist "C:\Program Files\nodejs\npm.cmd" set "PATH=C:\Program Files\nodejs;%PATH%"

REM Host port overrides from docker\.env (MYSQL_HOST_PORT / REDIS_HOST_PORT)
if exist "docker\.env" (
  for /f "usebackq tokens=1,* delims==" %%A in ("docker\.env") do (
    if /i "%%A"=="MYSQL_HOST_PORT" if not defined MYSQL_HOST_PORT set "MYSQL_HOST_PORT=%%B"
    if /i "%%A"=="REDIS_HOST_PORT" if not defined REDIS_HOST_PORT set "REDIS_HOST_PORT=%%B"
  )
)
if not defined MYSQL_HOST_PORT set "MYSQL_HOST_PORT=3306"
if not defined REDIS_HOST_PORT set "REDIS_HOST_PORT=6379"
set "MYSQL_PORT=%MYSQL_HOST_PORT%"
set "SPRING_DATA_REDIS_PORT=%REDIS_HOST_PORT%"
echo  mysql host port : %MYSQL_PORT%
echo  redis host port : %REDIS_HOST_PORT%

where docker >nul 2>nul
if errorlevel 1 (
  echo [ERROR] docker not found. Start Docker Desktop first.
  pause
  exit /b 1
)

echo [1/4] Starting infrastructure...
REM rustfs and tusd are REQUIRED by the upload path. Without them the symptom is
REM "small files upload fine, large files fail midway" with no tus entry in the
REM backend log at all, because tusd is hit directly by the browser.
docker compose -f docker\docker-compose.yml up -d mysql redis rabbitmq kafka neo4j qdrant elasticsearch rustfs tusd
if errorlevel 1 (
  echo [ERROR] docker compose failed. Is Docker Desktop running?
  pause
  exit /b 1
)

echo      Waiting for %MYSQL_PORT% / %REDIS_HOST_PORT% / 9092 / 9200 / 9000 / 1080 ...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\wait-ports.ps1" -Ports %MYSQL_PORT%,%REDIS_HOST_PORT%,9092,9200,9000,1080

echo.
echo [2/4] Starting backend in a new window ^(first build takes ~30s^)...
start "learning-backend" cmd /k "cd /d %~dp0backend && set MYSQL_PORT=%MYSQL_PORT%&& set SPRING_DATA_REDIS_PORT=%SPRING_DATA_REDIS_PORT%&& powershell -NoProfile -ExecutionPolicy Bypass -File run.ps1"

echo [3/4] Starting frontend in a new window...
start "learning-frontend" cmd /k "cd /d %~dp0frontend && npm run dev"

echo [4/4] Starting gateway (Redis rate limiter) on http://localhost:8088 ...
start "learning-gateway" cmd /k "cd /d %~dp0gateway && set REDIS_PORT=%REDIS_HOST_PORT%&& powershell -NoProfile -ExecutionPolicy Bypass -File run.ps1"

echo.
echo ========================================
echo  All started.
echo    frontend : http://localhost:5173
echo    backend  : http://localhost:8080
echo    logs UI  : http://localhost:5173/logs
echo.
echo  The upload bucket is created on first backend boot.
echo  If the backend window reports an error, read its first exception line.
echo ========================================
pause
endlocal
