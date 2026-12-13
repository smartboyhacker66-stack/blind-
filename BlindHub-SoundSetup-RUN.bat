@echo off
REM Blind Hub: ek hi file. Is file ko double-click karein.
REM Pehle Python 3 aur ffmpeg install hone chahiye (ffmpeg PATH mein ho).
REM Nai awazein "sounds" folder mein daalein. Internet se awazein lene ke liye
REM sources.csv file (naam,link,license) is folder mein rakhein.
cd /d "%~dp0"
if not exist "sounds" mkdir "sounds"
python sound_setup.py "%~dp0sounds" "%~dp0app\src\main\res\raw"
if errorlevel 1 echo Kuch galat hua. Upar ka message padhein.
echo.
echo Ho gaya. Ab app ka zip GitHub par upload karein.
pause
