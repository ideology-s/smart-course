@echo off
setlocal
cd /d "%~dp0"
set "PY=D:\Anaconda3\python.exe"
if not exist "%PY%" set "PY=python"
"%PY%" -X utf8 -u expert.py paper
if errorlevel 1 pause
