@echo off
rem Starts the account server in its own window, then the app. For email settings, set the variables in .env.example first.
cd /d "%~dp0"
call mvn -q clean package || exit /b 1
start "jobHunt account server" java -jar server\target\app\jobhunt-server.jar
timeout /t 3 >nul
java -jar desktop\target\app\jobhunt.jar
