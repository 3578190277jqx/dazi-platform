@echo off
chcp 936 >nul
setlocal enabledelayedexpansion
title 校园搭子组局平台 - 一键启动
cd /d "%~dp0"

echo ============================================================
echo    校园搭子组局平台  一键启动
echo    SpringBoot 2.7.18 + Spring Data Redis + Spring Data MongoDB
echo ------------------------------------------------------------
echo    运行环境全部取自项目 env 目录，不依赖机器上已安装的
echo    JDK / Maven / Redis / MongoDB
echo ============================================================
echo.

rem ============ 可修改的端口（被占用时会自动顺延） ============
set "APP_PORT=8080"
set "REDIS_PORT=6379"
set "MONGO_PORT=27017"
if not "%DAZI_APP_PORT%"==""   set "APP_PORT=%DAZI_APP_PORT%"
if not "%DAZI_REDIS_PORT%"=="" set "REDIS_PORT=%DAZI_REDIS_PORT%"
if not "%DAZI_MONGO_PORT%"=="" set "MONGO_PORT=%DAZI_MONGO_PORT%"

rem ==================== 1. 检测 JDK ====================
echo [1/6] 检测 JDK ...
set "JAVA_EXE="
set "JAVA_HOME_FOUND="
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
    if not errorlevel 1 set "JAVA_EXE=java"
)
if not defined JAVA_EXE (
    echo       [错误] 未找到 Java。
    echo              项目内置 JDK 应位于 env\jdk\bin\java.exe，
    echo              若缺失请重新解压完整的项目压缩包。
    echo.
    pause
    exit /b 1
)
if defined JAVA_HOME_FOUND set "JAVA_HOME=%JAVA_HOME_FOUND%"
echo       JDK: %JAVA_EXE%

rem ==================== 2. 启动 Redis ====================
echo.
echo [2/6] 启动 Redis（项目内置 env\redis）...
set /a PORT_TRY=0

:REDIS_LOOP
call :PORT_BUSY %REDIS_PORT%
if errorlevel 1 (
    "%~dp0env\redis\redis-cli.exe" -p %REDIS_PORT% ping >nul 2>nul
    if not errorlevel 1 (
        echo       端口 %REDIS_PORT% 上已有 Redis 在运行，直接复用
        goto REDIS_READY
    )
    echo       端口 %REDIS_PORT% 被其他程序占用，将尝试下一个端口
    set /a REDIS_PORT+=1
    set /a PORT_TRY+=1
    if !PORT_TRY! LSS 8 goto REDIS_LOOP
    echo       [错误] 连续 8 个端口都被占用，请修改本脚本顶部的 REDIS_PORT
    pause
    exit /b 1
)

start "Redis-%REDIS_PORT%" /min /D "%~dp0env\redis" "%~dp0env\redis\redis-server.exe" "%~dp0env\redis\redis-dazi.conf" --port %REDIS_PORT% --dir "%~dp0env\redis"
call :WAIT_PORT %REDIS_PORT% 20
if errorlevel 1 (
    echo       [错误] Redis 启动失败，请检查 env\redis 目录是否完整
    pause
    exit /b 1
)
:REDIS_READY
echo       Redis 就绪：127.0.0.1:%REDIS_PORT%

rem ==================== 3. 启动 MongoDB ====================
echo.
echo [3/6] 启动 MongoDB（项目内置 env\mongodb）...
set /a PORT_TRY=0
if not exist "%~dp0env\mongodb\data" mkdir "%~dp0env\mongodb\data"
if not exist "%~dp0env\logs" mkdir "%~dp0env\logs"

:MONGO_LOOP
call :PORT_BUSY %MONGO_PORT%
if errorlevel 1 (
    "%~dp0env\mongodb\bin\mongo.exe" --quiet --host 127.0.0.1 --port %MONGO_PORT% --eval "db.runCommand({ping:1})" >nul 2>nul
    if not errorlevel 1 (
        echo       端口 %MONGO_PORT% 上已有 MongoDB 在运行，直接复用
        goto MONGO_READY
    )
    echo       端口 %MONGO_PORT% 被其他程序占用，将尝试下一个端口
    set /a MONGO_PORT+=1
    set /a PORT_TRY+=1
    if !PORT_TRY! LSS 8 goto MONGO_LOOP
    echo       [错误] 连续 8 个端口都被占用，请修改本脚本顶部的 MONGO_PORT
    pause
    exit /b 1
)

start "MongoDB-%MONGO_PORT%" /min /D "%~dp0env\mongodb" "%~dp0env\mongodb\bin\mongod.exe" --dbpath "%~dp0env\mongodb\data" --port %MONGO_PORT% --bind_ip 127.0.0.1 --logpath "%~dp0env\logs\mongod.log" --logappend
call :WAIT_PORT %MONGO_PORT% 40
if errorlevel 1 (
    echo       [错误] MongoDB 启动失败，日志见 env\logs\mongod.log
    pause
    exit /b 1
)
:MONGO_READY
echo       MongoDB 就绪：127.0.0.1:%MONGO_PORT%  数据库 dazi_platform

rem ==================== 4. 检查 / 编译 jar ====================
echo.
echo [4/6] 检查应用 jar ...
if exist "%~dp0target\dazi-platform.jar" (
    echo       已找到 target\dazi-platform.jar
    goto APP_START
)

echo       未找到 jar，使用项目内置 Maven 打包（依赖已放在 env\m2，可离线构建）...
set "MVN_CMD="
if exist "%~dp0env\maven\bin\mvn.cmd" set "MVN_CMD=%~dp0env\maven\bin\mvn.cmd"
if not defined MVN_CMD if exist "C:\Data\Installpack\apache-maven-3.9.6\bin\mvn.cmd" set "MVN_CMD=C:\Data\Installpack\apache-maven-3.9.6\bin\mvn.cmd"
if not defined MVN_CMD (
    for %%i in (mvn.cmd) do set "MVN_CMD=%%~$PATH:i"
)
if not defined MVN_CMD (
    echo       [错误] 既没有 target\dazi-platform.jar，也没有找到 Maven。
    echo              项目内置 Maven 应位于 env\maven\bin\mvn.cmd。
    pause
    exit /b 1
)
if defined JAVA_HOME_FOUND set "JAVA_HOME=%JAVA_HOME_FOUND%"
echo       Maven: %MVN_CMD%
call "%MVN_CMD%" -B -DskipTests "-Dmaven.repo.local=%~dp0env\m2" package
if errorlevel 1 (
    echo       [错误] Maven 打包失败，请查看上面的编译日志
    pause
    exit /b 1
)

:APP_START
rem ==================== 5. 启动应用 ====================
echo.
echo [5/6] 启动 SpringBoot 应用（端口 %APP_PORT%）...
start "搭子平台-应用" "%JAVA_EXE%" -Dfile.encoding=UTF-8 -jar "%~dp0target\dazi-platform.jar" --server.port=%APP_PORT% --spring.redis.port=%REDIS_PORT% --spring.data.mongodb.port=%MONGO_PORT%

echo       等待应用就绪（首次启动会建索引并写入测试数据）...
set /a WAIT_COUNT=0
:WAIT_APP
call :HTTP_OK "http://127.0.0.1:%APP_PORT%/m0/health"
if not errorlevel 1 goto APP_READY
set /a WAIT_COUNT+=1
if !WAIT_COUNT! GEQ 90 (
    echo.
    echo       [提示] 90 秒内未检测到应用响应。
    echo              请查看 logs\dazi-platform.log 末尾的报错信息，
    echo              或检查端口 %APP_PORT% 是否被占用（可改脚本顶部 APP_PORT）。
    pause
    exit /b 1
)
ping -n 2 127.0.0.1 >nul
goto WAIT_APP

:APP_READY
echo.
echo ============================================================
echo    启动完成，环境已就绪
echo ------------------------------------------------------------
echo    环境自检 ： http://localhost:%APP_PORT%/m0/health
echo    模块接口 ： /m1 用户   /m2 匹配   /m3 报名   /m4 榜单
echo    Redis    ： 127.0.0.1:%REDIS_PORT%   已开启 AOF
echo    MongoDB  ： 127.0.0.1:%MONGO_PORT%   库 dazi_platform
echo ------------------------------------------------------------
echo    停止服务请双击：停止环境.bat      演示命令：演示脚本.bat
echo ============================================================
ping -n 5 127.0.0.1 >nul
exit /b 0

rem ============================================================
rem  子过程
rem ============================================================

rem 端口被占用返回 1，空闲返回 0
:PORT_BUSY
netstat -ano | findstr /C:":%~1" | findstr /C:"LISTENING" >nul 2>nul
if errorlevel 1 exit /b 0
exit /b 1

rem 等待端口进入监听：成功返回 0，超时返回 1
:WAIT_PORT
set /a _WAIT=0
:WAIT_PORT_LOOP
call :PORT_BUSY %~1
if errorlevel 1 exit /b 0
set /a _WAIT+=1
if !_WAIT! GEQ %~2 exit /b 1
ping -n 2 127.0.0.1 >nul
goto WAIT_PORT_LOOP

rem HTTP 接口可用返回 0
:HTTP_OK
where curl >nul 2>nul
if errorlevel 1 goto HTTP_OK_PS
curl -s -f --max-time 3 "%~1" >nul 2>nul
if not errorlevel 1 exit /b 0
exit /b 1

:HTTP_OK_PS
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $r = Invoke-WebRequest -UseBasicParsing -TimeoutSec 3 '%~1'; if ($r.StatusCode -eq 200) { exit 0 } else { exit 1 } } catch { exit 1 }" >nul 2>nul
exit /b %errorlevel%
