@echo off
title AI KeyBoard for Windows
cd /d "%~dp0windows"
set CSC=%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe
if not exist "%CSC%" set CSC=%WINDIR%\Microsoft.NET\Framework\v4.0.30319\csc.exe
if not exist "%CSC%" (
  echo The .NET Framework 4 compiler was not found on this PC.
  pause
  exit /b 1
)
if not exist build mkdir build
taskkill /im AiKeyboard.exe /f >nul 2>nul
"%CSC%" /nologo /codepage:65001 /target:winexe /platform:anycpu /out:build\AiKeyboard.exe /r:System.Windows.Forms.dll /r:System.Drawing.dll /r:System.Web.Extensions.dll AiKeyboardHelper\*.cs > build\build-log.txt 2>&1
if errorlevel 1 (
  echo The program could not be built:
  type build\build-log.txt
  if not "%1"=="--selftest" pause
  exit /b 1
)
start "" build\AiKeyboard.exe %1
