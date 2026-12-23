@echo off
title AI KeyBoard server
cd /d "%~dp0"

where node >nul 2>nul
if errorlevel 1 (
  echo Node.js is not installed. Get it from https://nodejs.org and run this again.
  pause
  exit /b 1
)
if not exist node_modules\tsx (
  echo Installing, first time only...
  call npm install || goto :fail
)
if not exist .env copy .env.example .env >nul
findstr /r "_API_KEY=.[A-Za-z0-9]" .env >nul
if errorlevel 1 (
  echo.
  echo No AI key yet. Notepad opens now: paste your key between the quotes, save, and close Notepad.
  notepad .env
)
echo Preparing...
call npm run build >nul || goto :fail
start "" http://localhost:3000
call npm start
:fail
echo.
echo The server stopped. If you did not close it yourself, read the message above.
pause
