@echo off
echo Retired: separate Ghost APKs must not be built or installed. Use the stable release workflow.
exit /b 1
setlocal EnableExtensions
rem Project Ghost: build, test, and reinstall the separate Ghost debug app.
rem Never touches stable com.droidlink.app. No push, no publish.
set "CHAT=C:\Users\campe\Documents\Codex\2026-12-16\new-chat"
set "TC=%CHAT%\work\toolchain"
set "JAVA_HOME=%TC%\java\jdk-21.0.13.1+2"
set "ANDROID_HOME=%TC%\android-sdk"
set "ANDROID_SDK_ROOT=%ANDROID_HOME%"
set "GRADLE_USER_HOME=%TC%\gradle"
set "PATH=%JAVA_HOME%\bin;%ANDROID_HOME%\platform-tools;%PATH%"
set "ADB=%ANDROID_HOME%\platform-tools\adb.exe"
set "LOG=%CHAT%\work\ghost-heartbeat-final.log"
set "OUT=%CHAT%\outputs\ProjectGhost"
cd /d "%~dp0.."

echo === Ghost build %DATE% %TIME% > "%LOG%"
"%ADB%" devices >> "%LOG%" 2>&1
set "DEVICE="
for /f "skip=1 tokens=1,2" %%a in ('%ADB% devices') do if "%%b"=="device" set "DEVICE=%%a"

if defined DEVICE (
  echo === Device %DEVICE%: unit tests, build, Odin instrumented tests >> "%LOG%"
  call gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:connectedDebugAndroidTest --console=plain >> "%LOG%" 2>&1
) else (
  echo === No authorized ADB device: unit tests and build only >> "%LOG%"
  call gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain >> "%LOG%" 2>&1
)
if errorlevel 1 (
  echo === RESULT: GRADLE_FAILED >> "%LOG%"
  goto :end
)

rem Unit test totals from JUnit XML
powershell -NoProfile -Command "$t=0;$f=0;$e=0;$s=0;Get-ChildItem 'app\build\test-results\testDebugUnitTest\*.xml'|%%{[xml]$x=Get-Content $_.FullName;$t+=[int]$x.testsuite.tests;$f+=[int]$x.testsuite.failures;$e+=[int]$x.testsuite.errors;$s+=[int]$x.testsuite.skipped};\"=== JVM unit tests: $t total, $f failures, $e errors, $s skipped\"" >> "%LOG%" 2>&1

set "APK=app\build\outputs\apk\debug\app-debug.apk"
findstr /c:"com.droidlink.app.ghost" "app\build\outputs\apk\debug\output-metadata.json" >nul
if errorlevel 1 (
  echo === RESULT: APK_NOT_GHOST_PACKAGE - install skipped >> "%LOG%"
  goto :end
)
copy /y "%APK%" "%OUT%\DroidLink-Ghost-heartbeat-debug.apk" >> "%LOG%" 2>&1
certutil -hashfile "%OUT%\DroidLink-Ghost-heartbeat-debug.apk" SHA256 >> "%LOG%" 2>&1

if not defined DEVICE (
  echo === RESULT: BUILD_OK_NO_DEVICE >> "%LOG%"
  goto :end
)
echo === Reinstalling Ghost app only >> "%LOG%"
"%ADB%" -s %DEVICE% install -r "%APK%" >> "%LOG%" 2>&1
if errorlevel 1 (
  echo === RESULT: INSTALL_FAILED >> "%LOG%"
  goto :end
)
"%ADB%" -s %DEVICE% shell am start -n com.droidlink.app.ghost/com.droidlink.app.MainActivity >> "%LOG%" 2>&1
"%ADB%" -s %DEVICE% shell dumpsys package com.droidlink.app.ghost | findstr /c:"versionName" >> "%LOG%" 2>&1
echo --- stable app check >> "%LOG%"
"%ADB%" -s %DEVICE% shell dumpsys package com.droidlink.app | findstr /c:"versionName" /c:"versionCode" >> "%LOG%" 2>&1
echo === RESULT: ALL_OK >> "%LOG%"

:end
echo === Done %TIME% >> "%LOG%"
endlocal
