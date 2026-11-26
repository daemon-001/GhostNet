@echo off
setlocal EnableExtensions DisableDelayedExpansion
rem Fixed release build: sign with the configured release key and save to releases.
rem Passwords are prompted securely; there are no signing or device menus.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\build-and-run.ps1" -Mode Release -BuildOnly -AutoSelectKey -NoPause %*
exit /b %errorlevel%
