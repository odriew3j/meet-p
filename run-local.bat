@echo off
chcp 65001 >nul
rem Run Meet-P locally on a LAN (access point or hotspot)
cd /d "%~dp0"
if exist .venv\Scripts\python.exe (
    .venv\Scripts\python.exe scripts\run_local.py %*
) else (
    py -3 scripts\run_local.py %* 2>nul || python scripts\run_local.py %*
)
pause
