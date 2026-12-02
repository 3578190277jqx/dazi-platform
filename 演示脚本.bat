@echo off
chcp 936 >nul
setlocal enabledelayedexpansion
title 校园搭子组局平台 - 演示脚本
cd /d "%~dp0"

set "B=http://127.0.0.1:8080"
set "R=%~dp0env\redis\redis-cli.exe"
set "M=%~dp0env\mongodb\bin\mongo.exe"

echo ============================================================
echo    演示脚本（先运行 一键启动环境.bat，等提示"环境已就绪"）
echo    每一步按任意键继续
echo ============================================================
pause >nul

echo.
echo [1/9] M0 环境自检：Redis 与 MongoDB 都连得上
echo ------------------------------------------------------------
curl -s "%B%/m0/health"
echo.
echo.
pause >nul

echo [2/9] M1 验证码限流：60 秒内第二次直接 429
echo ------------------------------------------------------------
echo ^> curl -X POST "%B%/m1/captcha?phone=13900001111"
curl -s -X POST "%B%/m1/captcha?phone=13900001111"
echo.
echo ^> curl -X POST "%B%/m1/captcha?phone=13900001111"   （再来一次）
curl -s -X POST "%B%/m1/captcha?phone=13900001111"
echo.
echo.
pause >nul

echo [3/9] M1 登录：密码正确发 token，错误累计 5 次锁定
echo ------------------------------------------------------------
echo ^> curl -X POST "%B%/m1/login" -d "{\"username\":\"linxiaoman\",\"password\":\"123456\"}"
curl -s -X POST "%B%/m1/login" -H "Content-Type: application/json" -d "{\"username\":\"linxiaoman\",\"password\":\"123456\"}"
echo.
echo.
pause >nul

echo [4/9] M2 匹配：第一次回源打分，第二次直接命中缓存
echo ------------------------------------------------------------
echo ^> curl "%B%/m2/match?userId=u1&type=学习"
curl -s "%B%/m2/match?userId=u1&type=学习"
echo.
echo ^> 同一句再跑一次
curl -s "%B%/m2/match?userId=u1&type=学习"
echo.
echo.
pause >nul

echo [5/9] M3 报名与候补：满员进候补，取消后自动递补
echo ------------------------------------------------------------
echo ^> curl -X POST "%B%/m3/a1/signup?userId=u6"
curl -s -X POST "%B%/m3/a1/signup?userId=u6"
echo.
echo ^> redis-cli LRANGE dazi:m3:waitlist:a1 0 -1
"%R%" LRANGE "dazi:m3:waitlist:a1" 0 -1
echo ^> curl -X POST "%B%/m3/a1/cancel?userId=u1"
curl -s -X POST "%B%/m3/a1/cancel?userId=u1"
echo.
echo.
pause >nul

echo [6/9] M4 点赞与榜单：Set 去重、String 计数、ZSet 排行
echo ------------------------------------------------------------
echo ^> curl -X POST "%B%/m4/like?activityId=a2&userId=u4"
curl -s -X POST "%B%/m4/like?activityId=a2&userId=u4"
echo.
echo ^> curl -X POST "%B%/m4/like?activityId=a2&userId=u4"   （重复点赞）
curl -s -X POST "%B%/m4/like?activityId=a2&userId=u4"
echo.
echo ^> redis-cli ZREVRANGE dazi:m4:heat:day:20261115 0 2 WITHSCORES
"%R%" ZREVRANGE "dazi:m4:heat:day:20261115" 0 2 WITHSCORES
echo.
echo.
pause >nul

echo [7/9] M5 评论统计：一条主评论带两条回复，聚合算平均分
echo ------------------------------------------------------------
echo ^> curl "%B%/m5/comments?activityId=a1"
curl -s "%B%/m5/comments?activityId=a1"
echo.
echo ^> curl "%B%/m5/comments/stats?activityId=a1"
curl -s "%B%/m5/comments/stats?activityId=a1"
echo.
echo ^> curl "%B%/m5/tags/common?userA=u1&userB=u2"
curl -s "%B%/m5/tags/common?userA=u1&userB=u2"
echo.
echo.
pause >nul

echo [8/9] M6 详情缓存与防重：两次读、一次改、两次提交
echo ------------------------------------------------------------
echo ^> curl "%B%/m6/activities/a1/detail"     （第一次回源）
curl -s "%B%/m6/activities/a1/detail"
echo.
echo ^> 再来一次     （命中缓存）
curl -s "%B%/m6/activities/a1/detail"
echo.
echo ^> curl -X POST "%B%/m6/activities/a1/submit?userId=u1"
curl -s -X POST "%B%/m6/activities/a1/submit?userId=u1"
echo.
echo ^> 10 秒内再点一次     （应 429）
curl -s -X POST "%B%/m6/activities/a1/submit?userId=u1"
echo.
echo.
pause >nul

echo [9/9] 底层看一眼：Redis 里有哪些键，Mongo 里文档长什么样
echo ------------------------------------------------------------
echo ^> redis-cli KEYS "dazi:*"
"%R%" KEYS "dazi:*"
echo.
echo ^> mongo dazi_platform --eval "db.party_activities.find({_id:'a1'})"
"%M%" --quiet dazi_platform --eval "printjson(db.party_activities.findOne({_id:'a1'}))"
echo.
echo.
echo ============================================================
echo    演示结束。重新演示请双击 停止环境.bat 后再一键启动，
echo    或在 Mongo 里执行 db.dropDatabase() 清空数据。
echo ============================================================
pause >nul
