@echo off
title YT Cutter Server
cd /d "%~dp0"

echo.
echo  ========================================
echo   YT Cutter - YouTube Clip Downloader
echo  ========================================
echo.

if not exist "venv" (
    echo [1/3] Virtual environment bana rahe hain...
    python -m venv venv
)

call venv\Scripts\activate.bat

echo [2/3] Dependencies install ho rahi hain...
pip install -r requirements.txt -q

echo [3/3] Server start ho raha hai...
echo.
echo  Phone se access karne ke liye:
echo  1. PC aur phone same WiFi pe hon
echo  2. Phone browser me ye address kholo:
echo.

for /f "tokens=2 delims=:" %%a in ('ipconfig ^| findstr /c:"IPv4"') do (
    for /f "tokens=1" %%b in ("%%a") do echo     http://%%b:8000
)

echo.
echo  PC pe: http://localhost:8000
echo.
echo  Band karne ke liye Ctrl+C dabao
echo  ========================================
echo.

cd backend
python -m uvicorn main:app --host 0.0.0.0 --port 8000
