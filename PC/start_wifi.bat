@echo off
title PhoneMic (Wi-Fi)
set /p PHONEIP=Type the phone IP shown in the PhoneMic app, then press Enter: 
python "%~dp0phonemic_receiver.py" --host %PHONEIP% --port 5555
pause
