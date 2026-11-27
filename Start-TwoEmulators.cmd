@echo off
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Start-TwoEmulators.ps1" -InstallApk
pause
