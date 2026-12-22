@echo off
echo Retired: separate Ghost APKs must not be built or published. Use the stable release workflow.
exit /b 1
setlocal
rem Publishes the Ghost test build as a GitHub PRE-RELEASE. Pushes branch + tag only; never touches main.
set "CHAT=C:\Users\campe\Documents\Codex\2026-12-16\new-chat"
set "LOG=%CHAT%\work\ghost-publish.log"
set "TAG=v4.0-beta-ghost1"
set "BRANCH=feat/v4.0-project-ghost"
set "APK=%CHAT%\outputs\ProjectGhost\DroidLink-4.0-beta-ghost1-test.apk"
cd /d "%~dp0.."
set "GIT=git"
where git >nul 2>&1 || for /d %%d in ("%LOCALAPPDATA%\GitHubDesktop\app-*") do if exist "%%d\resources\app\git\cmd\git.exe" set "GIT=%%d\resources\app\git\cmd\git.exe"
echo === Publish %DATE% %TIME% > "%LOG%"
copy /y "app\build\outputs\apk\debug\app-debug.apk" "%APK%" >> "%LOG%" 2>&1
certutil -hashfile "%APK%" SHA256 >> "%LOG%" 2>&1
"%GIT%" remote -v >> "%LOG%" 2>&1
"%GIT%" status --short >> "%LOG%" 2>&1
"%GIT%" tag -a %TAG% -m "DroidLink 4.0 beta Ghost test build 1 (pre-release)" >> "%LOG%" 2>&1
set "GCM_INTERACTIVE=never"
set "GIT_TERMINAL_PROMPT=0"
"%GIT%" push origin HEAD:refs/heads/%BRANCH% >> "%LOG%" 2>&1 || (echo === RESULT: PUSH_FAILED >> "%LOG%" & goto :end)
"%GIT%" push origin %TAG% >> "%LOG%" 2>&1 || (echo === RESULT: TAG_PUSH_FAILED >> "%LOG%" & goto :end)
echo === Branch and tag pushed >> "%LOG%"
where gh >> "%LOG%" 2>&1 || (echo === RESULT: PUSHED_NO_GH_CLI >> "%LOG%" & goto :end)
gh auth status >> "%LOG%" 2>&1 || (echo === RESULT: PUSHED_GH_NOT_SIGNED_IN >> "%LOG%" & goto :end)
gh release create %TAG% "%APK%" --repo Aihoward/DroidLink --prerelease --verify-tag --title "DroidLink 4.0 Beta - Ghost test build 1" --notes-file "%CHAT%\work\ghost-release-notes.md" >> "%LOG%" 2>&1 && (echo === RESULT: PUBLISHED >> "%LOG%") || (echo === RESULT: RELEASE_CREATE_FAILED >> "%LOG%")
:end
echo === Done %TIME% >> "%LOG%"
endlocal
