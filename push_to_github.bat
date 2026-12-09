@echo off
setlocal EnableDelayedExpansion
title Blind Hub - New key, Firebase and GitHub upload
cd /d "%~dp0"
set "REPO=smartboyhacker66-stack/blind-"
set "KS=blindhub-release-2.jks"
set "KSINFO=blindhub-release-2-info.txt"
set "KSB64=blindhub-release-2-base64.txt"
set "KALIAS=blindhub2"
set "KDONE=blindhub-release-2.secrets-done"
set "APPID=1:602243358817:android:aa0b14dedd1d5e5b68ca20"

echo ================================================
echo  Blind Hub: new key, Firebase and GitHub upload
echo ================================================
echo.
echo Step 1 of 4: checking tools
call :fixpath
call :ensure git "Git.Git"
where git >nul 2>&1
if errorlevel 1 goto nogit
call :ensure keytool "EclipseAdoptium.Temurin.17.JDK"
call :ensure gh "GitHub.cli"
echo   Tools checked.
echo.

echo Step 2 of 4: brand new release key ^(old key is not touched^)
if exist "%KS%" goto haskey
where keytool >nul 2>&1
if errorlevel 1 goto nojava
echo   Creating a new release key. Please wait.
for /f %%P in ('powershell -NoProfile -Command "-join ((48..57)+(65..90)+(97..122) | Get-Random -Count 20 | ForEach-Object {[char]$_})"') do set "PASS=%%P"
keytool -genkeypair -keystore "%KS%" -alias %KALIAS% -keyalg RSA -keysize 2048 -validity 10000 -storepass %PASS% -keypass %PASS% -dname "CN=Blind Indian Tech Support, O=Blind Indian Tech Support, C=IN" >nul 2>&1
if errorlevel 1 goto keyfail
certutil -encode -f "%KS%" key_b64.tmp >nul
findstr /v /c:"-----" key_b64.tmp > "%KSB64%"
del key_b64.tmp
> "%KSINFO%" echo KEYSTORE_PASSWORD=%PASS%
>> "%KSINFO%" echo KEY_PASSWORD=%PASS%
>> "%KSINFO%" echo KEY_ALIAS=%KALIAS%
if not exist "%USERPROFILE%\Documents\BlindHub-keys" mkdir "%USERPROFILE%\Documents\BlindHub-keys"
copy /y "%KS%" "%USERPROFILE%\Documents\BlindHub-keys\" >nul
copy /y "%KSINFO%" "%USERPROFILE%\Documents\BlindHub-keys\" >nul
echo   New key created. A backup copy is in Documents\BlindHub-keys.
echo   Your keystore password is: %PASS%
echo   Write it down. Never share the key files. They are NOT uploaded to GitHub.
:haskey
echo   Key ready: %KS%
echo.

set "KSPASS="
if exist "%KSINFO%" for /f "tokens=1,* delims==" %%a in (%KSINFO%) do if "%%a"=="KEYSTORE_PASSWORD" set "KSPASS=%%b"

echo Step 2a: giving the new key to GitHub ^(Secrets^)
if exist "%KDONE%" ( echo   Already done. & goto secretsdone )
if "!KSPASS!"=="" ( echo   Password file missing. Skipping Secrets. & goto secretsdone )
where gh >nul 2>&1
if errorlevel 1 ( echo   GitHub CLI missing. Skipping Secrets. & goto secretsdone )
gh auth status >nul 2>&1
if errorlevel 1 ( echo   GitHub login needed. Follow the steps on screen. & gh auth login )
set "SECFAIL="
gh secret set KEYSTORE_BASE64 --repo %REPO% < "%KSB64%"
if errorlevel 1 set "SECFAIL=1"
gh secret set KEYSTORE_PASSWORD --repo %REPO% --body "!KSPASS!"
if errorlevel 1 set "SECFAIL=1"
gh secret set KEY_PASSWORD --repo %REPO% --body "!KSPASS!"
if errorlevel 1 set "SECFAIL=1"
gh secret set KEY_ALIAS --repo %REPO% --body "%KALIAS%"
if errorlevel 1 set "SECFAIL=1"
if defined SECFAIL ( echo   Could not set GitHub Secrets. Run this file again after gh auth login. ) else ( > "%KDONE%" echo done & echo   GitHub Secrets updated. )
:secretsdone
echo.

echo Step 2b of 4: Firebase fingerprints and google-services.json ^(best effort, never stops the upload^)
if exist firebase_app_id.txt set /p APPID=<firebase_app_id.txt
where firebase >nul 2>&1
if errorlevel 1 ( echo   Firebase CLI not found. Skipping. Install: npm install -g firebase-tools & goto afterfb )
call firebase projects:list >nul 2>&1
if errorlevel 1 ( echo   Firebase login needed. A browser will open. & call firebase login )
if "!KSPASS!"=="" goto fbconfig
where keytool >nul 2>&1
if errorlevel 1 goto fbconfig
set "SHA1=" & set "SHA256="
for /f "tokens=1,* delims=:" %%a in ('keytool -list -v -keystore "%KS%" -alias %KALIAS% -storepass !KSPASS! 2^>nul ^| findstr /c:"SHA1:" /c:"SHA256:"') do (
  set "k=%%a" & set "v=%%b"
  set "k=!k: =!" & set "v=!v: =!"
  if "!k!"=="SHA1" set "SHA1=!v!"
  if "!k!"=="SHA256" set "SHA256=!v!"
)
if "!SHA1!"=="" ( echo   Could not read the key fingerprint. Skipping. & goto fbconfig )
echo   SHA-1:   !SHA1!
echo   SHA-256: !SHA256!
> fingerprints.txt echo SHA1=!SHA1!
>> fingerprints.txt echo SHA256=!SHA256!
call firebase apps:android:sha:create !APPID! !SHA1!
call firebase apps:android:sha:create !APPID! !SHA256!
:fbconfig
call firebase apps:sdkconfig android !APPID! --out app\google-services.json
if errorlevel 1 ( echo   Could not download google-services.json. The upload continues. ) else ( echo   app\google-services.json updated. )
:afterfb
echo.

echo Step 3 of 4: saving your changes
git init -q
git -c core.autocrlf=false -c core.safecrlf=false add .
git config user.name >nul 2>&1 || git config user.name "BlindHub"
git config user.email >nul 2>&1 || git config user.email "blindhub@users.noreply.github.com"
git commit -q -m "Blind Hub update" >nul 2>&1
git branch -M main
git remote remove origin >nul 2>&1
git remote add origin https://github.com/%REPO%.git
echo   Changes saved.
echo.

echo Step 4 of 4: uploading to GitHub (this may take a minute)
git push -q -u origin main --force
if errorlevel 1 goto pushfail
echo.
echo ================================================
echo  SUCCESS. Your code is on GitHub.
echo  The app builds by itself now.
echo  Waiting for the build. Files will download here automatically.
echo  Bonus tip: go and drink some chai. You earned it.
echo ================================================
echo.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0get-builds.ps1"
goto end

:ensure
where %~1 >nul 2>&1 && goto :eof
echo   %~1 not found. Installing %~2 ...
where winget >nul 2>&1 || ( echo   winget is missing. Please install %~2 yourself. & goto :eof )
winget install -e --id %~2 --silent --accept-package-agreements --accept-source-agreements >nul 2>&1
call :fixpath
goto :eof

:fixpath
set "PATH=%ProgramFiles%\nodejs;%ProgramFiles%\Git\cmd;%ProgramFiles%\GitHub CLI;%APPDATA%\npm;%PATH%"
for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\jdk*") do set "PATH=%%~fD\bin;!PATH!"
for /d %%D in ("%ProgramFiles%\Java\jdk*") do set "PATH=%%~fD\bin;!PATH!"
goto :eof

:nogit
echo ERROR: Git is not installed. Install Git for Windows, then run this again.
goto end
:nojava
echo ERROR: Java is not installed. Install JDK 17, then run this again.
goto end
:keyfail
echo ERROR: Could not create the release key. Check Java and try again.
goto end
:pushfail
echo ERROR: Upload failed. Check your GitHub login and internet, then run again.
goto end
:end
echo.
pause
