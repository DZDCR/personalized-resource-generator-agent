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
echo  mysql %MYSQL_PORT% / redis %REDIS_HOST_PORT% / rabbitmq 5672
echo  kafka 9092 (KRaft, learning.event)
echo  neo4j 7687 / qdrant 6333 / elasticsearch 9200 / rustfs 9000 / tusd 1080
echo ========================================
echo.

where docker >nul 2>nul
if errorlevel 1 (
  echo [ERROR] docker not found. Start Docker Desktop first.
  pause
  exit /b 1
)

docker compose -f docker\docker-compose.yml up -d mysql redis rabbitmq kafka neo4j qdrant elasticsearch rustfs tusd
if errorlevel 1 (
  echo [ERROR] docker compose failed.
  pause
  exit /b 1
)

echo.
echo Waiting for %MYSQL_PORT% / %REDIS_HOST_PORT% / 9092 / 9200 / 9000 / 1080 ...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\wait-ports.ps1" -Ports %MYSQL_PORT%,%REDIS_HOST_PORT%,9092,9200,9000,1080

echo.
echo ========================================
echo  Infrastructure ready. Now run LearningApplication in IDEA.
echo    backend : http://localhost:8080
echo    logs UI : http://localhost:5173/logs   (frontend: npm run dev)
if not "%MYSQL_PORT%"=="3306" echo  IDEA Run Config env: MYSQL_PORT=%MYSQL_PORT%
if not "%REDIS_HOST_PORT%"=="6379" echo  IDEA Run Config env: SPRING_DATA_REDIS_PORT=%REDIS_HOST_PORT%
echo.
echo  Stop everything : docker compose -f docker\docker-compose.yml stop
echo ========================================
pause
endlocal
