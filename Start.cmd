@echo off
cd /d "%~dp0"
if not exist "target\url-shortener-1.0.jar" call Rebuild.cmd
if not exist "target\url-shortener-1.0.jar" exit /b 1
echo Open http://localhost:8080 after the application starts
java -jar target\url-shortener-1.0.jar --server.address=127.0.0.1
pause
