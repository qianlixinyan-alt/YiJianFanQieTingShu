@echo off
chcp 65001 >nul
setlocal

echo ============================================
echo  番茄接力 - 推送到 GitHub
echo ============================================
echo.
echo 把仓库地址粘进来，形如：
echo   https://github.com/用户名/仓库名.git
echo.
set /p REPOURL=仓库地址：

if "%REPOURL%"=="" (
    echo 没有输入地址，退出。
    pause
    exit /b 1
)

git remote remove origin 2>nul
git remote add origin "%REPOURL%"
git branch -M main

echo.
echo 正在推送，如果弹出浏览器登录窗口，登录一下就行...
echo.
git push -u origin main

if errorlevel 1 (
    echo.
    echo 推送失败。常见原因：
    echo   1. 地址粘错或仓库不存在
    echo   2. 仓库不是空的（建的时候勾了 README）
    echo   3. 没登录 GitHub 账号
    echo.
) else (
    echo.
    echo 推送成功，去 Actions 页面看编译进度。
    echo.
)

pause
