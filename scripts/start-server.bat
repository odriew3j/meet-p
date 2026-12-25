@echo off
rem Runs the Python server of this folder for use behind a Cloudflare Tunnel.
cd /d "%~dp0.."
if not exist .venv py -m venv .venv
if not exist .venv\Scripts\python.exe (echo Python 3.12+ is required & pause & exit /b 1)
.venv\Scripts\python.exe -m pip install -q -r requirements.txt
rem Change to 0.0.0.0 only for a direct LAN test.
set MEETP_HOST=127.0.0.1
set MEETP_PORT=8765
echo Meet-P server: http://localhost:8765
.venv\Scripts\python.exe -m meetp.server
pause
