@echo off
setlocal EnableExtensions
chcp 65001 >nul
title Android APK Builder

REM Run from the folder containing this BAT file.
cd /d "%~dp0"
set "PROJECT_DIR=%CD%"
set "REPO_URL=https://github.com/farazicomputerservice-lab/RubikaButtonTest.git"
set "ACTIONS_URL=https://github.com/farazicomputerservice-lab/RubikaButtonTest/actions"
set "GIT_EXE="

echo ==================================================
echo             ANDROID APK BUILDER
echo ==================================================
echo Project: %PROJECT_DIR%
echo.
echo This window will stay open until you press a key.
echo.

if not exist "%PROJECT_DIR%\settings.gradle" goto :project_error
if not exist "%PROJECT_DIR%\app\build.gradle" goto :project_error
if not exist "%PROJECT_DIR%\.github\workflows\build.yml" goto :workflow_error

REM Find Git from PATH first, then common installation folders.
for /f "delims=" %%G in ('where.exe git.exe 2^>nul') do if not defined GIT_EXE set "GIT_EXE=%%G"
if not defined GIT_EXE if exist "%ProgramFiles%\Git\cmd\git.exe" set "GIT_EXE=%ProgramFiles%\Git\cmd\git.exe"
if not defined GIT_EXE if exist "%ProgramFiles%\Git\bin\git.exe" set "GIT_EXE=%ProgramFiles%\Git\bin\git.exe"
if not defined GIT_EXE if exist "%LOCALAPPDATA%\Programs\Git\cmd\git.exe" set "GIT_EXE=%LOCALAPPDATA%\Programs\Git\cmd\git.exe"

if not defined GIT_EXE goto :git_error
echo [OK] Git found:
echo %GIT_EXE%
"%GIT_EXE%" --version
if errorlevel 1 goto :git_error

REM Confirm this folder is a Git repository.
"%GIT_EXE%" -C "%PROJECT_DIR%" rev-parse --is-inside-work-tree >nul 2>&1
if errorlevel 1 goto :repo_init
goto :repo_ready

:repo_init
echo [INFO] Initializing Git repository...
"%GIT_EXE%" -C "%PROJECT_DIR%" init
if errorlevel 1 goto :failed

:repo_ready
"%GIT_EXE%" -C "%PROJECT_DIR%" config user.name >nul 2>&1
if errorlevel 1 "%GIT_EXE%" -C "%PROJECT_DIR%" config user.name "farazicomputerservice-lab"
"%GIT_EXE%" -C "%PROJECT_DIR%" config user.email >nul 2>&1
if errorlevel 1 "%GIT_EXE%" -C "%PROJECT_DIR%" config user.email "farazicomputerservice@gmail.com"

"%GIT_EXE%" -C "%PROJECT_DIR%" remote get-url origin >nul 2>&1
if errorlevel 1 goto :add_remote
"%GIT_EXE%" -C "%PROJECT_DIR%" remote set-url origin "%REPO_URL%"
if errorlevel 1 goto :failed
goto :remote_ready

:add_remote
"%GIT_EXE%" -C "%PROJECT_DIR%" remote add origin "%REPO_URL%"
if errorlevel 1 goto :failed

:remote_ready
echo.
echo [INFO] Adding project files...
"%GIT_EXE%" -C "%PROJECT_DIR%" add -A
if errorlevel 1 goto :failed

echo [INFO] Creating a commit to start a fresh APK build...
"%GIT_EXE%" -C "%PROJECT_DIR%" commit --allow-empty -m "Trigger Android APK build"
if errorlevel 1 goto :failed

echo.
echo [INFO] Pushing project to GitHub...
echo Complete GitHub sign-in in your browser if Git requests it.
"%GIT_EXE%" -C "%PROJECT_DIR%" branch -M main
if errorlevel 1 goto :failed
"%GIT_EXE%" -C "%PROJECT_DIR%" push -u origin main
if errorlevel 1 goto :push_error

echo.
echo [SUCCESS] Project pushed to GitHub.
echo Opening GitHub Actions page...
start "" "%ACTIONS_URL%"
echo.
echo Wait for the latest run to finish successfully, then download app-debug from Artifacts.
goto :finish

:project_error
echo [ERROR] Android project files were not found.
echo Keep this BAT file directly inside the project folder.
goto :finish

:workflow_error
echo [ERROR] .github\workflows\build.yml was not found.
echo The GitHub Actions workflow file is missing.
goto :finish

:git_error
echo [ERROR] Git could not be found or did not run correctly.
echo Open a new PowerShell window and check: git --version
echo If that works, tell me the output of: where.exe git
goto :finish

:push_error
echo [ERROR] Git push failed.
echo Check your internet connection and GitHub sign-in, then run this BAT again.
goto :finish

:failed
echo [ERROR] A command failed. Read the messages above and send me a screenshot.
goto :finish

:finish
echo.
echo ==================================================
echo Script finished. This window will remain open.
echo Press any key to close this window.
echo ==================================================
pause >nul
endlocal
