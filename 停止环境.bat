@echo off
chcp 936 >nul
title 校园搭子组局平台 - 停止环境
cd /d "%~dp0"

echo ============================================================
echo    停止 校园搭子组局平台 相关进程
echo    只停止本项目目录下的 java / redis-server / mongod
echo ============================================================
echo.

powershell -NoProfile -ExecutionPolicy Bypass -Command "Get-CimInstance Win32_Process | Where-Object { ($_.Name -eq 'java.exe' -or $_.Name -eq 'redis-server.exe' -or $_.Name -eq 'mongod.exe') -and $_.CommandLine -like '*dazi-platform*' } | ForEach-Object { Write-Host ('  [stop] ' + $_.Name + '  PID ' + $_.ProcessId); Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }"

echo.
echo 如果上面没有列出任何进程，说明相关服务已经停止。
echo 停止完成。
ping -n 4 127.0.0.1 >nul
exit /b 0
