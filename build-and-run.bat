@echo off
setlocal EnableExtensions DisableDelayedExpansion
rem Passwords are prompted securely by PowerShell, never passed through cmd.exe.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\build-and-run.ps1" %*
exit /b %errorlevel%
