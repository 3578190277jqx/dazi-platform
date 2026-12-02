@echo off
chcp 936 >nul
setlocal enabledelayedexpansion
title 校园搭子组局平台 - 编译打包
cd /d "%~dp0"

echo ============================================================
echo    编译打包（含 19 个单元测试）
echo    使用项目内置 JDK 与 Maven，依赖取自 env\m2，可离线构建
echo ============================================================
echo.

set "JAVA_HOME_FOUND="
set "JAVA_EXE="
if exist "%~dp0env\jdk\bin\java.exe" (
    set "JAVA_EXE=%~dp0env\jdk\bin\java.exe"
    set "JAVA_HOME_FOUND=%~dp0env\jdk"
)
if not defined JAVA_EXE if exist "C:\Data\Installpack\jdk17\bin\java.exe" (
    set "JAVA_EXE=C:\Data\Installpack\jdk17\bin\java.exe"
    set "JAVA_HOME_FOUND=C:\Data\Installpack\jdk17"
)
if not defined JAVA_EXE if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" (
    set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
    set "JAVA_HOME_FOUND=%JAVA_HOME%"
)
if not defined JAVA_EXE (
    where java >nul 2>nul
    if errorlevel 1 (
        echo [错误] 未找到 Java，项目内置 JDK 应位于 env\jdk\bin\java.exe
        pause
        exit /b 1
    )
    set "JAVA_EXE=java"
)
if defined JAVA_HOME_FOUND set "JAVA_HOME=%JAVA_HOME_FOUND%"
echo 使用 JDK：%JAVA_EXE%
echo JAVA_HOME：%JAVA_HOME%
echo.

set "MVN_CMD="
if exist "%~dp0env\maven\bin\mvn.cmd" set "MVN_CMD=%~dp0env\maven\bin\mvn.cmd"
if not defined MVN_CMD if exist "C:\Data\Installpack\apache-maven-3.9.6\bin\mvn.cmd" set "MVN_CMD=C:\Data\Installpack\apache-maven-3.9.6\bin\mvn.cmd"
if not defined MVN_CMD (
    for %%i in (mvn.cmd) do set "MVN_CMD=%%~$PATH:i"
)
if not defined MVN_CMD (
    echo [错误] 未找到 Maven，项目内置 Maven 应位于 env\maven\bin\mvn.cmd
    pause
    exit /b 1
)
echo 使用 Maven：%MVN_CMD%
echo 本地仓库：%~dp0env\m2
echo.

call "%MVN_CMD%" -B clean package "-Dmaven.repo.local=%~dp0env\m2"
if errorlevel 1 (
    echo.
    echo [失败] 编译或测试未通过，请查看上面的日志
    pause
    exit /b 1
)

echo.
echo ============================================================
echo    打包成功： target\dazi-platform.jar
echo    双击 一键启动环境.bat 即可运行
echo ============================================================
pause
exit /b 0
