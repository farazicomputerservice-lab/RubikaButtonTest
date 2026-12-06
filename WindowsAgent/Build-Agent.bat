@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"
title Build Rubika PC Shutdown Agent

echo ================================================
echo        RUBIKA PC SHUTDOWN AGENT BUILDER
echo ================================================
echo.
where.exe dotnet >nul 2>&1
if errorlevel 1 (
  echo [ERROR] .NET SDK not found.
  echo Install the .NET 8 SDK, then open a new terminal.
  goto :finish
)

dotnet --version
echo.
echo Publishing a self-contained Windows x64 service...
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Build-Publish.ps1"
if errorlevel 1 (
  echo.
  echo [ERROR] Build failed. Read the output above.
  goto :finish
)
echo.
echo [SUCCESS] Windows agent published.
echo Output: %~dp0publish\RubikaPcAgent.exe

goto :finish

:finish
echo.
echo Press any key to close this window.
pause >nul
endlocal
