@echo off
setlocal EnableExtensions
title Blind Hub v7.0 - Firebase Google sign-in setup
cd /d "%~dp0"
set "BH_ROOT=%~dp0"
set "PKG=com.blindindiantech.blindcarrom"
set "FB=npx --yes firebase-tools"
set "APPS=%TEMP%\bh_apps.json"
set "GS=%TEMP%\bh_google-services.json"
set "SHALOG=%TEMP%\bh_sha.txt"

call :say "Welcome to the Blind Hub Firebase setup. I will guide you step by step and speak every step. Nothing is changed on your computer outside this project folder, except the final zip file in your Downloads folder."

rem ---------- Step 1: tools ----------
call :say "Step 1 of 6. Checking that Java and Node are installed."
where keytool >nul 2>&1
if errorlevel 1 goto nojava
where node >nul 2>&1
if errorlevel 1 goto nonode
where npx >nul 2>&1
if errorlevel 1 goto nonode
call :say "Java and Node are ready."

rem ---------- Step 2: release key ----------
call :say "Step 2 of 6. Checking your release key."
if exist upload.jks goto haskey
call :say "No release key was found. Creating a new one. Please wait."
for /f %%P in ('powershell -NoProfile -Command "-join ((48..57)+(65..90)+(97..122) | Get-Random -Count 20 | ForEach-Object {[char]$_})"') do set "PASS=%%P"
keytool -genkeypair -keystore upload.jks -alias blindhub -keyalg RSA -keysize 2048 -validity 10000 -storepass %PASS% -keypass %PASS% -dname "CN=Blind Indian Tech Support, O=Blind Indian Tech Support, C=IN" >nul 2>&1
if errorlevel 1 goto keyfail
certutil -encode -f upload.jks upload_b64.tmp >nul
findstr /v /c:"-----" upload_b64.tmp > keystore_base64.txt
del upload_b64.tmp
> keystore_info.txt echo KEYSTORE_PASSWORD=%PASS%
>> keystore_info.txt echo KEY_PASSWORD=%PASS%
>> keystore_info.txt echo KEY_ALIAS=blindhub
call :say "A new release key was created. Keep upload dot jks and keystore info dot txt safe. They are never uploaded."
:haskey
set "KSPASS="
set "KSALIAS=blindhub"
if exist keystore_info.txt (
  for /f "usebackq tokens=1,* delims==" %%A in ("keystore_info.txt") do (
    if "%%A"=="KEYSTORE_PASSWORD" set "KSPASS=%%B"
    if "%%A"=="KEY_ALIAS" set "KSALIAS=%%B"
  )
)
if not defined KSPASS (
  call :say "Type the password of your release key and press Enter."
  set /p "KSPASS=Release key password: "
)

rem ---------- Step 3: fingerprints ----------
call :say "Step 3 of 6. Reading the SHA fingerprints from your keys."
set "REL1="
set "REL256="
for /f "tokens=2" %%S in ('keytool -list -v -keystore upload.jks -alias %KSALIAS% -storepass "%KSPASS%" 2^>nul ^| findstr /C:"SHA1:"') do set "REL1=%%S"
for /f "tokens=2" %%S in ('keytool -list -v -keystore upload.jks -alias %KSALIAS% -storepass "%KSPASS%" 2^>nul ^| findstr /C:"SHA256:"') do set "REL256=%%S"
if not defined REL1 goto shafail
if not defined REL256 goto shafail
set "DBG1="
set "DBG256="
if exist "%USERPROFILE%\.android\debug.keystore" (
  for /f "tokens=2" %%S in ('keytool -list -v -keystore "%USERPROFILE%\.android\debug.keystore" -alias androiddebugkey -storepass android 2^>nul ^| findstr /C:"SHA1:"') do set "DBG1=%%S"
  for /f "tokens=2" %%S in ('keytool -list -v -keystore "%USERPROFILE%\.android\debug.keystore" -alias androiddebugkey -storepass android 2^>nul ^| findstr /C:"SHA256:"') do set "DBG256=%%S"
)
> firebase-fingerprints.txt echo Release key SHA-1:   %REL1%
>> firebase-fingerprints.txt echo Release key SHA-256: %REL256%
if defined DBG1 >> firebase-fingerprints.txt echo Debug key SHA-1:     %DBG1%
if defined DBG256 >> firebase-fingerprints.txt echo Debug key SHA-256:   %DBG256%
echo.
type firebase-fingerprints.txt
echo.
call :say "Fingerprints found and saved in the file firebase fingerprints dot txt."

rem ---------- Step 4: Firebase login and project ----------
call :say "Step 4 of 6. Linking Firebase. A browser window will open. Sign in with the Google account that owns your Firebase project."
call %FB% login
if errorlevel 1 goto loginfail
echo.
call :say "Your Firebase projects are listed on the screen."
call %FB% projects:list
:askproj
set "PROJ="
call :say "Type your Firebase project ID and press Enter. If you only press Enter, blind indian tech support will be used."
set /p "PROJ=Firebase project ID: "
if not defined PROJ set "PROJ=blind-indian-tech-support"
call :say "Checking the project."
call %FB% apps:list ANDROID --project %PROJ% --json > "%APPS%" 2>nul
if errorlevel 1 goto badproj
set "BH_APPS=%APPS%"
set "BH_PKG=%PKG%"
set "BH_APPID=%TEMP%\bh_appid.txt"
if exist "%BH_APPID%" del "%BH_APPID%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$t = Get-Content -Raw $env:BH_APPS; $i = $t.IndexOf('{'); if ($i -lt 0) { exit 3 }; $j = $t.Substring($i) | ConvertFrom-Json; $a = @($j.result) | Where-Object { $_.namespace -eq $env:BH_PKG -or $_.packageName -eq $env:BH_PKG } | Select-Object -First 1; if ($a) { Set-Content -NoNewline -Path $env:BH_APPID -Value $a.appId; exit 0 } else { exit 1 }"
if errorlevel 3 goto badproj
if errorlevel 1 goto createapp
goto gotapp
:createapp
call :say "The Android app is not in Firebase yet. Creating it now."
call %FB% apps:create ANDROID "Blind Hub" --package-name %PKG% --project %PROJ% --json > "%APPS%" 2>nul
if errorlevel 1 goto createfail
powershell -NoProfile -ExecutionPolicy Bypass -Command "$t = Get-Content -Raw $env:BH_APPS; $i = $t.IndexOf('{'); if ($i -lt 0) { exit 3 }; $j = $t.Substring($i) | ConvertFrom-Json; $a = @($j.result)[0]; if ($a -and $a.appId) { Set-Content -NoNewline -Path $env:BH_APPID -Value $a.appId; exit 0 } else { exit 1 }"
if errorlevel 1 goto createfail
:gotapp
set /p APPID=<"%BH_APPID%"
if not defined APPID goto createfail
call :say "Android app found. Adding your SHA fingerprints to Firebase."
call :addsha %REL1%
call :addsha %REL256%
if defined DBG1 call :addsha %DBG1%
if defined DBG256 call :addsha %DBG256%

rem ---------- Step 5: enable Google provider, download config ----------
set "TRIES=0"
:enableprov
set /a TRIES+=1
call :say "Step 5 of 6. Now you must turn on Google sign-in in the Firebase website. I will open the page. Press the Google row, switch Enable on, choose your support email, and press Save. Then come back to this window and press Enter."
start "" "https://console.firebase.google.com/project/%PROJ%/authentication/providers"
pause
call :say "Downloading the app configuration."
if exist "%GS%" del "%GS%"
call %FB% apps:sdkconfig ANDROID %APPID% --project %PROJ% --out "%GS%" >nul 2>&1
set "BH_GS=%GS%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $j = Get-Content -Raw $env:BH_GS | ConvertFrom-Json; $ok = $false; foreach ($c in $j.client) { if ($c.client_info.android_client_info.package_name -eq $env:BH_PKG) { foreach ($o in $c.oauth_client) { if ($o.client_type -eq 3) { $ok = $true } } } }; if ($ok) { exit 0 } else { exit 2 } } catch { exit 3 }"
if not errorlevel 1 goto gsok
if %TRIES% GEQ 3 goto gsfail
call :say "The configuration does not contain Google sign-in yet. Google sign-in is probably not enabled or not saved. Let us try again."
goto enableprov
:gsok
copy /y "%GS%" "app\google-services.json" >nul
if errorlevel 1 goto gsfail
call :say "The file google services dot json was saved in the app folder."

rem ---------- Server note ----------
echo.
echo Render server: the server reads the Firebase project from FIREBASE_KEY automatically.
echo If your Render FIREBASE_KEY belongs to another project, add FIREBASE_PROJECT_ID = %PROJ%
echo | set /p "=%PROJ%" | clip
call :say "The server needs no new setting if its Firebase key belongs to the project %PROJ%. The project ID was copied to your clipboard in case you need it in Render."

rem ---------- Step 6: package ----------
call :say "Step 6 of 6. Packing the complete project into a clean zip file. Secret keys are left out of the zip."
set "BH_ZIP=%USERPROFILE%\Downloads\BlindHub-v7.0-ready.zip"
if not exist "%USERPROFILE%\Downloads" mkdir "%USERPROFILE%\Downloads"
powershell -NoProfile -ExecutionPolicy Bypass -Command "Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem; $root = (Resolve-Path $env:BH_ROOT).Path.TrimEnd([char]92); $zipPath = $env:BH_ZIP; if (Test-Path $zipPath) { Remove-Item $zipPath -Force }; $skipDirs = @('.git','node_modules','build','.gradle','.idea','dist'); $skipExt = @('.jks','.keystore'); $skipNames = @('keystore_base64.txt','keystore_info.txt','local.properties','firebase-key.json'); $zip = [System.IO.Compression.ZipFile]::Open($zipPath, 'Create'); try { Get-ChildItem -LiteralPath $root -Recurse -File -Force | ForEach-Object { $rel = $_.FullName.Substring($root.Length + 1); $parts = $rel.Split([char]92); $skip = $false; for ($i = 0; $i -lt $parts.Length - 1; $i++) { if ($skipDirs -contains $parts[$i]) { $skip = $true } }; if ($skipExt -contains $_.Extension.ToLower()) { $skip = $true }; if ($skipNames -contains $_.Name) { $skip = $true }; if ($_.Name -like '*-adminsdk-*.json') { $skip = $true }; if (-not $skip) { [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $_.FullName, 'BlindHub/' + $rel.Replace([string][char]92, '/'), 'Optimal') } } } finally { $zip.Dispose() }"
if errorlevel 1 goto zipfail
if not exist "%BH_ZIP%" goto zipfail
call :say "The zip file BlindHub v7 point 0 ready is saved in your Downloads folder. I will open the folder."
start "" explorer.exe /select,"%BH_ZIP%"

call :say "Do you want to upload the project to GitHub now so the app builds? Press Y for yes or N for no."
choice /c YN /n /m "Upload to GitHub now? Y or N: "
if errorlevel 2 goto done
if exist push_to_github.bat call push_to_github.bat
goto done

:done
echo.
call :say "All done. Reminder: when the app is on the Play Store, copy the App signing SHA one and SHA 256 from the Play Console, App integrity page, and add them in Firebase project settings, so Google sign-in also works for Play Store installs. Goodbye."
goto end

rem ---------- errors ----------
:nojava
call :say "Java is not installed. Install JDK 17, then run this file again."
goto end
:nonode
call :say "Node dot js is not installed. I will open the download page. Install the LTS version, then run this file again."
start "" "https://nodejs.org/en/download"
goto end
:keyfail
call :say "Could not create the release key. Check Java and try again."
goto end
:shafail
call :say "Could not read the fingerprints. The key password may be wrong. Check keystore info dot txt and run this file again."
goto end
:loginfail
call :say "Firebase login failed. Check your internet and run this file again."
goto end
:badproj
call :say "Could not read that project. Check the project ID, and make sure you signed in with the right Google account. Let us try again."
goto askproj
:createfail
call :say "Could not create or find the Android app in Firebase. Open the Firebase console, add an Android app with package name com blindindiantech blindcarrom, then run this file again."
start "" "https://console.firebase.google.com/project/%PROJ%/settings/general"
goto end
:gsfail
call :say "I could not get a configuration with Google sign-in. In the Firebase website, open Authentication, Sign-in method, enable Google, save, then run this file again."
goto end
:zipfail
call :say "Packing the zip file failed. Check that your Downloads folder is writable and run this file again."
goto end
:end
echo.
pause
endlocal
exit /b 0

rem ---------- helpers ----------
:say
echo %~1
set "BH_SAY=%~1"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { Add-Type -AssemblyName System.Speech; $s = New-Object System.Speech.Synthesis.SpeechSynthesizer; $s.Speak($env:BH_SAY) } catch { }" >nul 2>&1
exit /b 0

:addsha
call %FB% apps:android:sha:create %APPID% %~1 --project %PROJ% > "%SHALOG%" 2>&1
if not errorlevel 1 exit /b 0
findstr /i /c:"already" "%SHALOG%" >nul 2>&1
if not errorlevel 1 exit /b 0
set "NOCOLON=%~1"
set "NOCOLON=%NOCOLON::=%"
call %FB% apps:android:sha:create %APPID% %NOCOLON% --project %PROJ% > "%SHALOG%" 2>&1
if not errorlevel 1 exit /b 0
findstr /i /c:"already" "%SHALOG%" >nul 2>&1
if not errorlevel 1 exit /b 0
call :say "Warning. One fingerprint could not be added. You can add it by hand in Firebase project settings. It is listed in firebase fingerprints dot txt."
exit /b 0
