@echo off
setlocal EnableDelayedExpansion
title Blind Hub - Sab kuchh ek saath
cd /d "%~dp0"
set "REPO=smartboyhacker66-stack/blind-"
set "KS=blindhub-release-2.jks"
set "BK=%USERPROFILE%\Documents\BlindHub-keys"
set "PROJ=blind-indian-tech-support"
set "APPID=1:66236014649:android:3dc901a854d76f45b1ade8"

echo ================================================
echo  Blind Hub: signing aur GitHub - sab ek saath
echo ================================================
echo.

echo Step 1: check
if not exist "%KS%" ( echo ERROR: %KS% is folder mein nahin hai. & goto end )
where keytool >nul 2>&1 || ( echo ERROR: keytool (JDK) nahin mila. & goto end )
where gh >nul 2>&1 || ( echo ERROR: GitHub CLI (gh) nahin mili. winget install GitHub.cli & goto end )
where git >nul 2>&1 || ( echo ERROR: Git nahin mila. & goto end )
echo   Sab tools mil gaye.
echo.

echo Step 2: alias aur password
set "ALIAS=" & set "PASS="
if exist blindhub-release-2-info.txt (
  for /f "tokens=1,* delims==" %%a in (blindhub-release-2-info.txt) do (
    if "%%a"=="KEYSTORE_PASSWORD" set "PASS=%%b"
    if "%%a"=="KEY_ALIAS" set "ALIAS=%%b"
  )
  echo   Info file se alias aur password padh liya.
) else (
  echo   Note: blindhub-release-2-info.txt nahin mili, password poochha jaayega.
)
if "!ALIAS!"=="" set "ALIAS=blindhub2"
if "!PASS!"=="" (
  set /p PASS=Keystore password likhiye (info file nahin mili): 
)
if "!PASS!"=="" ( echo ERROR: Password khali hai. & goto end )
keytool -list -keystore "%KS%" -alias "!ALIAS!" -storepass "!PASS!" >nul 2>&1
if errorlevel 1 ( echo ERROR: Alias ya password galat hai. Kuchh nahin badla gaya. & goto end )
echo   Sahi hai.
echo.

echo Step 3: SHA-1 aur SHA-256
keytool -list -v -keystore "%KS%" -alias "!ALIAS!" -storepass "!PASS!" > key_output.txt 2>&1
set "SHA1=" & set "SHA256="
for /f "tokens=2" %%v in ('findstr /c:"SHA1:" key_output.txt') do set "SHA1=%%v"
for /f "tokens=2" %%v in ('findstr /c:"SHA256:" key_output.txt') do set "SHA256=%%v"
if "!SHA1!"=="" ( echo ERROR: Fingerprint nahin nikla. & goto end )
echo   SHA-1:   !SHA1!
echo   SHA-256: !SHA256!
> sha1.txt echo !SHA1!
> sha256.txt echo !SHA256!
echo.

echo Step 4: GitHub Secrets (wahi chaabi)
gh auth status >nul 2>&1 || gh auth login
certutil -encode -f "%KS%" key_b64.tmp >nul
findstr /v /c:"-----" key_b64.tmp > key_b64.txt
del key_b64.tmp
gh secret set KEYSTORE_BASE64 --repo %REPO% < key_b64.txt
gh secret set KEYSTORE_PASSWORD --repo %REPO% --body "!PASS!"
gh secret set KEY_PASSWORD --repo %REPO% --body "!PASS!"
gh secret set KEY_ALIAS --repo %REPO% --body "!ALIAS!"
del key_b64.txt
echo   Secrets set ho gaye.
echo.


echo Step 5: backup aur GitHub par upload
if not exist "%BK%" mkdir "%BK%"
copy /y "%KS%" "%BK%\" >nul
call push_to_github.bat
goto end

:end
echo.
pause
