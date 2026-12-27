@echo off
setlocal
cd /d "%~dp0"
pushd ui
call npm.cmd ci || goto failed
call npm.cmd run build || goto failed
popd
call mvnw.cmd clean package || goto failed
echo Build succeeded. Run Start.cmd now.
exit /b 0
:failed
echo Build failed. Check the first error above.
pause
exit /b 1
