@echo off
chcp 65001 >nul
title Blind Hub - Google sign-in setup
cd /d "%~dp0"
echo ==============================================
echo  Blind Hub: Google config setup, then Git push
echo ==============================================
echo.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\setup-google.ps1"
if errorlevel 1 goto failed
echo.
echo Starting the Git push now.
call "%~dp0push_to_github.bat"
goto end
:failed
echo.
echo Setup stopped. Read the message above, fix it, and run this file again.
pause
:end
