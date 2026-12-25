@echo off
chcp 65001 >nul
title 青鸟慢递 - 后端服务 (8081)
cd /d "%~dp0backend"

netstat -ano | findstr ":8081 " | findstr "LISTENING" >nul
if %errorlevel%==0 (
    echo 后端服务已在 8081 端口运行中，无需重复启动。
    pause
    exit /b 0
)

if not exist "target\qingniao-backend-1.0.0.jar" (
    echo 未找到 jar 包，正在执行 Maven 打包...
    call mvn -o -DskipTests package
)

if "%DASHSCOPE_API_KEY%"=="" (
    for /f "tokens=2,*" %%a in ('reg query HKCU\Environment /v DASHSCOPE_API_KEY 2^>nul ^| findstr DASHSCOPE_API_KEY') do set "DASHSCOPE_API_KEY=%%b"
)

echo 正在启动青鸟慢递后端（AI 语义识别已随环境 Key 自动启用）...
java -jar target\qingniao-backend-1.0.0.jar
pause
