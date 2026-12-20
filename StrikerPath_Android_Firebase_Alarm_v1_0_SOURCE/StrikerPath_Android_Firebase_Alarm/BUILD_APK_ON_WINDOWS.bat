@echo off
setlocal
cd /d "%~dp0"
echo Build mit Android Studio / Android SDK + Gradle.
where gradle >nul 2>nul
if errorlevel 1 (
  echo Gradle nicht gefunden. Projekt in Android Studio oeffnen: Build - Build APK(s).
  echo Alternative ohne Installation: GitHub Actions, siehe START_HIER_DE.txt.
  pause
  exit /b 1
)
call gradle :app:assembleDebug
if errorlevel 1 (echo BUILD fehlgeschlagen& pause & exit /b 1)
echo APK: app\build\outputs\apk\debug\app-debug.apk
pause
