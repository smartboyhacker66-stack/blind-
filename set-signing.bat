@echo off
setlocal EnableDelayedExpansion
title Blind Hub - Signing key setup (same key every time)
cd /d "%~dp0"
set "REPO=smartboyhacker66-stack/blind-"
set "KS=blindhub-release-2.jks"
set "BK=%USERPROFILE%\Documents\BlindHub-keys"

echo ================================================
echo  Blind Hub: signing key ko GitHub par set karna
echo  (nayi key nahin banegi, sirf wahi key use hogi)
echo ================================================
echo.

if not exist "%KS%" ( echo ERROR: %KS% is folder mein nahin hai. & pause & exit /b )
where keytool >nul 2>&1 || ( echo ERROR: keytool nahin mila. JDK install kijiye. & pause & exit /b )
where gh >nul 2>&1 || ( echo ERROR: GitHub CLI nahin mili. winget install GitHub.cli, phir dobara chalaiye. & pause & exit /b )

set /p ALIAS=Alias likhiye (Enter dabane par blindhub2): 
if "!ALIAS!"=="" set "ALIAS=blindhub2"
set /p PASS=Keystore password likhiye: 
if "!PASS!"=="" ( echo Password khali hai. & pause & exit /b )

echo.
echo Check kar raha hoon ki password aur alias sahi hain...
keytool -list -keystore "%KS%" -alias !ALIAS! -storepass !PASS! >nul 2>&1
if errorlevel 1 ( echo ERROR: Alias ya password galat hai. Kuchh nahin badla gaya. & pause & exit /b )
echo   Sahi hai.

keytool -list -v -keystore "%KS%" -alias !ALIAS! -storepass !PASS! 2>nul | findstr /c:"SHA1:" /c:"SHA256:"
echo.

echo GitHub login check...
gh auth status >nul 2>&1 || gh auth login

certutil -encode -f "%KS%" key_b64.tmp >nul
findstr /v /c:"-----" key_b64.tmp > key_b64.txt
del key_b64.tmp

gh secret set KEYSTORE_BASE64 --repo %REPO% < key_b64.txt
gh secret set KEYSTORE_PASSWORD --repo %REPO% --body "!PASS!"
gh secret set KEY_PASSWORD --repo %REPO% --body "!PASS!"
gh secret set KEY_ALIAS --repo %REPO% --body "!ALIAS!"
del key_b64.txt

if not exist "%BK%" mkdir "%BK%"
copy /y "%KS%" "%BK%\" >nul
echo.
echo Ho gaya. GitHub par wahi key set hai.
echo Backup: %BK%
echo Ab push_to_github.bat chalaiye. Is key ko kabhi naya mat banaiye.
pause
