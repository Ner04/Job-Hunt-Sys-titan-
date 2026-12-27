@echo off
rem Builds desktop\dist\jobHunt-version.exe. Run on Windows with JDK 21, Maven and WiX Toolset 3.
rem Signs it when WIN_CERT_FILE and WIN_CERT_PASSWORD are set.
if "%JOBHUNT_SERVER%"=="" (echo Set JOBHUNT_SERVER to your account server first. & exit /b 1)
if "%APP_VERSION%"=="" set APP_VERSION=1.0.0
cd /d "%~dp0"
call mvn -q clean package || exit /b 1
if exist dist rmdir /s /q dist
jpackage --type exe --name jobHunt --app-version %APP_VERSION% --input target/app --main-jar jobhunt.jar --dest dist ^
  --add-modules java.base,java.desktop,java.naming,java.net.http,java.security.sasl,java.sql,jdk.crypto.ec,jdk.httpserver ^
  --icon icons\jobhunt.ico --vendor "sys titan" --win-per-user-install --win-menu --win-shortcut --win-upgrade-uuid 6f1c1c0e-6a55-4a5d-9a3b-0f6f0b1d7e21 --java-options -Xmx512m --java-options "-Djobhunt.server=%JOBHUNT_SERVER%" || exit /b 1
if not "%WIN_CERT_FILE%"=="" (
  signtool sign /f "%WIN_CERT_FILE%" /p "%WIN_CERT_PASSWORD%" /fd sha256 /tr http://timestamp.digicert.com /td sha256 "dist\jobHunt-%APP_VERSION%.exe" || exit /b 1
)
dir dist
