@echo off
title AI KeyBoard live check
chcp 65001 >nul
cd /d "%~dp0"
echo Checking real answers. This takes about 3 minutes.
call npm run check:live
echo.
echo Saved in live-check-report.txt
pause
