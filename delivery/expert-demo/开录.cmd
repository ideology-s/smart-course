@echo off
setlocal
cd /d "%~dp0"
set "PY=D:\Anaconda3\python.exe"
if not exist "%PY%" set "PY=python"
if not exist ".local\stage1-pending.txt" (
  if not exist ".local\materials\*.csv" (
    echo Please drag the original material ZIP onto this launcher for first setup.
    if "%~1"=="" goto failed
    "%PY%" -X utf8 -u expert.py setup --zip "%~1"
  ) else (
    "%PY%" -X utf8 -u expert.py setup
  )
  if errorlevel 1 goto failed
)
"%PY%" -X utf8 -u expert.py open
if errorlevel 1 goto failed
exit /b 0
:failed
pause
exit /b 1
