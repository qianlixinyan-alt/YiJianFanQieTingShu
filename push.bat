@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion
cd /d "%~dp0"

echo ============================================
echo  番茄接力 - 推送到 GitHub
echo ============================================
echo.

git remote get-url origin >nul 2>&1
if errorlevel 1 (
    echo 还没有配置仓库地址。
    set /p REPOURL=粘贴仓库地址（https://...）：
    git remote add origin "!REPOURL!"
)

git branch -M main

:trypush
echo.
echo 正在推送，如果弹出浏览器登录窗口，登录一次就行...
echo.
git push -u origin main
if errorlevel 1 goto failed

echo.
echo 推送成功。
echo 去 Actions 页面看编译进度，跑完在页面底部 Artifacts 下载 APK。
goto end

:failed
echo.
echo 推送失败。通常是这三个原因：
echo   1. 仓库还没有在网页上点 "Create repository"
echo   2. 地址不对
echo   3. 没有登录 GitHub 账号（或登录过期）
echo.
set /p NEWURL=地址不对就粘新地址，直接回车退出：
if not "!NEWURL!"=="" (
    git remote set-url origin "!NEWURL!"
    goto trypush
)

:end
echo.
pause
