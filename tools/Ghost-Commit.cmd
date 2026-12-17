@echo off
setlocal
rem Local commit only. No push.
set "LOG=C:\Users\campe\Documents\Codex\2026-12-16\new-chat\work\ghost-commit.log"
cd /d "%~dp0.."
set "GIT=git"
where git >nul 2>&1 || for /d %%d in ("%LOCALAPPDATA%\GitHubDesktop\app-*") do if exist "%%d\resources\app\git\cmd\git.exe" set "GIT=%%d\resources\app\git\cmd\git.exe"
echo === Commit %DATE% %TIME% > "%LOG%"
"%GIT%" branch --show-current >> "%LOG%" 2>&1
"%GIT%" add -A app/src tools development >> "%LOG%" 2>&1
"%GIT%" status --short >> "%LOG%" 2>&1
"%GIT%" commit -m "fix: resend idle analog state and keep held D-pad through analog packets" >> "%LOG%" 2>&1
"%GIT%" log --oneline -3 >> "%LOG%" 2>&1
echo === Done >> "%LOG%"
endlocal
