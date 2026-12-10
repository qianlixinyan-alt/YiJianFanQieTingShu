@echo off
cd /d "%~dp0"
echo ============================================
echo  NovelRelay - push to GitHub
echo ============================================
echo.
git remote remove origin 1>nul 2>nul
git remote add origin https://github.com/qianlixinyan-alt/YiJianFanQieTingShu.git
git branch -M main
echo Remote:
git remote get-url origin
echo.
echo Pushing... a browser window should open. Please log in there.
echo.
git push -u origin main
echo.
echo Exit code: %errorlevel%
echo.
echo If a branch line or "Everything up-to-date" appeared above, it worked.
echo Then open the Actions tab on GitHub to watch the build.
echo.
pause
