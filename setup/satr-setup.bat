@echo off
rem Satr TV setup: turns on the two permissions Google TV has no screen for.
rem   1) Display over other apps   (needed: subtitles over Netflix, Shahid, ...)
rem   2) Notification access       (optional: auto-sync with the other app's play/pause)
cd /d "%~dp0"
set ADB=adb\adb.exe
echo.
echo  ================  Satr TV setup  ================
echo.
echo  On the TV first:
echo   Settings ^> System ^> About ^> click "Android TV OS build" 7 times
echo   Settings ^> System ^> Developer options ^> turn on "USB debugging"
echo.
echo  The TV address is shown on the Satr home screen (example 192.168.1.20).
echo.
set /p TV=Type the TV address and press Enter:
if "%TV%"=="" goto :eof
echo.
echo  If your TV only has "Wireless debugging" with a pairing code, type P.
set /p MODE=Otherwise just press Enter:
if /I "%MODE%"=="P" goto pair
set TARGET=%TV%:5555
goto connect

:pair
echo.
echo  On the TV open Wireless debugging ^> "Pair device with pairing code".
set /p PAIRPORT=Type the PORT shown next to the IP address in the pairing window:
set /p CODE=Type the 6-digit pairing code:
%ADB% pair %TV%:%PAIRPORT% %CODE%
echo.
set /p PORT=Now type the PORT shown on the main Wireless debugging screen:
set TARGET=%TV%:%PORT%

:connect
%ADB% disconnect >nul 2>&1
%ADB% connect %TARGET%
echo.
echo  If the TV asks "Allow USB debugging?", tick "Always allow" and choose OK.
pause
%ADB% -s %TARGET% shell appops set com.satr.tv SYSTEM_ALERT_WINDOW allow
%ADB% -s %TARGET% shell cmd notification allow_listener com.satr.tv/com.satr.tv.MediaListener
echo.
echo  Check (should say "allow"):
%ADB% -s %TARGET% shell appops get com.satr.tv SYSTEM_ALERT_WINDOW
echo.
echo  Done. Open Satr on the TV: both permissions should have a green tick.
echo.
pause
