@echo off
rem ---------------------------------------------------------------------------
rem  Starts the observer screen full screen on the TV, with sound allowed from
rem  the start, so the UN jukebox plays without anyone clicking.
rem
rem  1. Set GAME_URL below to the address of the game server.
rem  2. Double-click this file. Close the window again with Alt+F4.
rem
rem  It uses its own browser profile (in %LOCALAPPDATA%\xmas-jukebox-tv), so it
rem  starts fresh even when Edge or Chrome is already open, and it remembers the
rem  observer login between starts. Delete that folder to undo everything.
rem ---------------------------------------------------------------------------

set GAME_URL=http://localhost:8080/

set PROFILE=%LOCALAPPDATA%\xmas-jukebox-tv
set FLAGS=--kiosk --autoplay-policy=no-user-gesture-required --no-first-run --user-data-dir="%PROFILE%"

set EDGE=%ProgramFiles(x86)%\Microsoft\Edge\Application\msedge.exe
if not exist "%EDGE%" set EDGE=%ProgramFiles%\Microsoft\Edge\Application\msedge.exe
set CHROME=%ProgramFiles%\Google\Chrome\Application\chrome.exe
if not exist "%CHROME%" set CHROME=%LOCALAPPDATA%\Google\Chrome\Application\chrome.exe

if exist "%EDGE%" (
  start "" "%EDGE%" %FLAGS% --edge-kiosk-type=fullscreen "%GAME_URL%"
  goto :eof
)
if exist "%CHROME%" (
  start "" "%CHROME%" %FLAGS% "%GAME_URL%"
  goto :eof
)
echo Could not find Microsoft Edge or Google Chrome on this PC.
pause
