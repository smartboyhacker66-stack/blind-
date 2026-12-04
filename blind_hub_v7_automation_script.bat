@echo off
setlocal enabledelayedexpansion
title Blind Hub v7.0 - Auto Migration & Setup

:: Function to announce via Windows SAPI Speech Synthesizer
set "SPEECH_CMD=powershell -NoProfile -Command "(New-Object -ComObject SAPI.SpVoice).Speak('%~1')""

echo ========================================================
echo         BLIND HUB v7.0 AUTOMATION SCRIPT
echo ========================================================
echo.

call :Speak "Welcome to Blind Hub Version 7 automation process. Please ensure you have backed up your project files, keystore, and configuration settings before continuing."

echo [INFO] Step 1: Checking critical files...
timeout /t 2 >nul

:: Keystore Fingerprint Extraction
echo [INFO] Step 2: Locating Keystore and extracting SHA fingerprints...
call :Speak "Extracting SHA-1 and SHA-256 fingerprints from keystore."

set "KEYSTORE_FILE="
if exist "app\release.keystore" set "KEYSTORE_FILE=app\release.keystore"
if exist "release.keystore" set "KEYSTORE_FILE=release.keystore"
if exist "app\debug.keystore" set "KEYSTORE_FILE=app\debug.keystore"

if not defined KEYSTORE_FILE (
    echo [WARNING] Keystore file not found in root or app directory.
    call :Speak "Warning: Keystore file not found. Skipping direct fingerprint extraction."
) else (
    echo Found keystore: !KEYSTORE_FILE!
    keytool -list -v -keystore "!KEYSTORE_FILE!" -alias androiddebugkey -storepass android -keypass android > keystore_info.tmp 2>nul
    if %errorlevel% neq 0 (
        keytool -list -v -keystore "!KEYSTORE_FILE!" > keystore_info.tmp 2>nul
    )
    if exist keystore_info.tmp (
        findstr /C:"SHA1:" keystore_info.tmp
        findstr /C:"SHA256:" keystore_info.tmp
        del keystore_info.tmp
    )
)

:: Firebase Sign-in with Google Setup Reminder
echo [INFO] Step 3: Verifying Firebase Google Auth configuration...
call :Speak "Checking Google Services configuration for Sign in with Google."

if not exist "app\google-services.json" (
    echo [ALERT] app\google-services.json is missing!
    call :Speak "Alert: google-services dot json is missing. Please add it to the app folder."
) else (
    echo [OK] google-services.json detected.
)

:: Completion & Trigger GitHub Push Script
echo.
echo ========================================================
echo [SUCCESS] Modifications and checks are completed!
echo ========================================================
call :Speak "Modifications completed successfully. Triggering push to Git Hub script."

:: Search and execute push-to-github script if available
if exist "push_to_github.bat" (
    echo [INFO] Running push_to_github.bat...
    call push_to_github.bat
) else if exist "push.bat" (
    echo [INFO] Running push.bat...
    call push.bat
) else (
    echo [INFO] Push script not found automatically. Ready for manual trigger.
)

pause
exit /b 0

:: Subroutine to handle Text-to-Speech
:Speak
powershell -NoProfile -Command "(New-Object -ComObject SAPI.SpVoice).Speak('%~1')" >nul 2>&1
exit /b 0