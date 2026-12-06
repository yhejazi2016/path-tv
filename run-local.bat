@echo off
rem Path TV - run the website locally (double-click this file).
rem Opens http://localhost:3000 in your browser. Close this window to stop the site.

cd /d "%~dp0web"

where npm >nul 2>nul
if errorlevel 1 (
  echo Node.js is not installed. Get it from https://nodejs.org and try again.
  pause
  exit /b 1
)

if not exist node_modules (
  echo Installing packages, first run only...
  call npm install || goto :fail
)

if not exist public\data\countries.json (
  echo Downloading the channel list...
  call npm run sync || goto :fail
)

rem Same stream proxy as the live site, for channels that need a special User-Agent / Referer.
set NEXT_PUBLIC_PROXY_URL=https://path-tv-proxy.path-tv-proxy.workers.dev

start "" cmd /c "timeout /t 8 >nul & start http://localhost:3000"
echo Starting Path TV at http://localhost:3000 ...
call npm run dev
goto :eof

:fail
echo Something went wrong, see the messages above.
pause
exit /b 1
