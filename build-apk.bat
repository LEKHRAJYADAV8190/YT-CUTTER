@echo off
title YT Cutter - Build Android APK
cd /d "%~dp0android"

if not defined JAVA_HOME (
    if exist "C:\Program Files\Microsoft\jdk-17.0.19.10-hotspot" (
        set "JAVA_HOME=C:\Program Files\Microsoft\jdk-17.0.19.10-hotspot"
    )
)

if not defined ANDROID_HOME (
    if exist "%LOCALAPPDATA%\Android\Sdk" (
        set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
    )
)

if not defined ANDROID_HOME (
    echo ERROR: Android SDK nahi mila.
    echo Android Studio install karo ya ANDROID_HOME set karo.
    pause
    exit /b 1
)

echo ANDROID_HOME=%ANDROID_HOME%
echo.

if not exist "gradlew.bat" (
    echo Gradle wrapper setup ho raha hai...
    where gradle >nul 2>&1
    if errorlevel 1 (
        echo Gradle install nahi hai. Android Studio se project kholo:
        echo   android\ folder -^> Open in Android Studio -^> Build APK
        pause
        exit /b 1
    )
    gradle wrapper --gradle-version 8.2
)

echo APK build ho rahi hai...
call gradlew.bat assembleDebug

if errorlevel 1 (
    echo.
    echo Build fail. Android Studio se try karo.
    pause
    exit /b 1
)

echo.
echo ========================================
echo  APK ready!
echo  Location:
echo  android\app\build\outputs\apk\debug\app-debug.apk
echo ========================================
echo.
echo Phone me install karne ke liye ye APK copy karo.
pause
