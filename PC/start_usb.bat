@echo off
title PhoneMic (USB)
set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
if not exist "%ADB%" set "ADB=adb"
echo Linking phone over USB...
"%ADB%" forward tcp:5555 tcp:5555
if errorlevel 1 (
  echo.
  echo adb failed. Plug in the phone, turn on USB debugging, and accept the prompt on the phone.
  pause
  exit /b 1
)
python "%~dp0phonemic_receiver.py" --host 127.0.0.1 --port 5555
pause
