@echo off
cd /d "%~dp0"
echo ============================================
echo  NovelRelay - push to GitHub
echo ============================================
echo.
git remote get-url origin >nul 2>&1
if errorlevel 1 goto askurl

:trypush
echo Pushing... a browser window may open for GitHub login.
echo.
git push -u origin main
if errorlevel 1 goto failed
echo.
echo OK. Check the Actions tab on GitHub to see the build.
goto end

:askurl
echo No remote configured yet.
set /p REPOURL=Repo URL: 
git remote add origin "%REPOURL%"
goto trypush

:failed
echo.
echo Push failed. Check these:
echo   1. Repo exists (you clicked Create repository)
echo   2. URL is correct
echo   3. You are logged in to GitHub
echo.
set /p NEWURL=New URL, or press Enter to quit: 
if "%NEWURL%"=="" goto end
git remote set-url origin "%NEWURL%"
goto trypush

:end
echo.
pause
