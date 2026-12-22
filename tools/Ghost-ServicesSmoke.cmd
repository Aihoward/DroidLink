@echo off
echo Retired: this helper installs a debug test app. Use the signed stable update and its release checks.
exit /b 1
setlocal EnableExtensions
rem Opt-in live Firebase/TURN smoke test for the Ghost app. Creates and deletes one temporary room.
set "CHAT=C:\Users\campe\Documents\Codex\2026-12-16\new-chat"
set "TC=%CHAT%\work\toolchain"
set "JAVA_HOME=%TC%\java\jdk-21.0.13.1+2"
set "ANDROID_HOME=%TC%\android-sdk"
set "ANDROID_SDK_ROOT=%ANDROID_HOME%"
set "GRADLE_USER_HOME=%TC%\gradle"
set "PATH=%JAVA_HOME%\bin;%ANDROID_HOME%\platform-tools;%PATH%"
set "ADB=%ANDROID_HOME%\platform-tools\adb.exe"
set "LOG=%CHAT%\work\ghost-services-smoke.log"
cd /d "%~dp0.."
echo === Ghost services smoke %DATE% %TIME% > "%LOG%"
call gradlew.bat :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.droidlink.app.GhostServicesSmokeTest -Pandroid.testInstrumentationRunnerArguments.ghostServices=1 --console=plain >> "%LOG%" 2>&1
if errorlevel 1 (echo === RESULT: SMOKE_FAILED >> "%LOG%") else (echo === RESULT: SMOKE_OK >> "%LOG%")
"%ADB%" install -r "app\build\outputs\apk\debug\app-debug.apk" >> "%LOG%" 2>&1
"%ADB%" shell am start -n com.droidlink.app.ghost/com.droidlink.app.MainActivity >> "%LOG%" 2>&1
echo === Done %TIME% >> "%LOG%"
endlocal
