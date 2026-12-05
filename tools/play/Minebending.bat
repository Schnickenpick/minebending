@echo off
rem Minebending: double-click to update the mods and open the Minecraft Launcher.
rem Always fetches the newest updater script from GitHub; falls back to the last downloaded copy when offline.
title Minebending
set "MBDIR=%APPDATA%\.minebending-tools"
if not exist "%MBDIR%" mkdir "%MBDIR%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ProgressPreference='SilentlyContinue'; [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12; try { Invoke-WebRequest 'https://raw.githubusercontent.com/Schnickenpick/minebending/main/tools/play/minebending-play.ps1' -OutFile '%MBDIR%\minebending-play.ps1.new' -UseBasicParsing; Move-Item -Force '%MBDIR%\minebending-play.ps1.new' '%MBDIR%\minebending-play.ps1' } catch { Write-Host 'Offline - using the last downloaded updater.' }"
if not exist "%MBDIR%\minebending-play.ps1" (
  echo Could not download the updater. Check your internet connection.
  if not defined MB_NO_LAUNCH pause
  exit /b 1
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%MBDIR%\minebending-play.ps1"
if errorlevel 1 (
  echo.
  echo Something went wrong - see the messages above.
  if not defined MB_NO_LAUNCH pause
  exit /b 1
)
