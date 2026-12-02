# 校园搭子组局平台（最小后端版）

## 从 GitHub 源码运行

安装 JDK 17 和 Maven，启动 Redis 与 MongoDB，然后运行 `mvn package` 和 `java -jar target/dazi-platform.jar`。服务默认使用本机 6379 和 27017 端口。可通过 `APP_PORT`、`REDIS_HOST`、`REDIS_PORT`、`MONGO_HOST`、`MONGO_PORT` 环境变量调整。

原课程压缩包自带 `env/`。下方批处理说明针对该离线包。GitHub 版本保存项目源码，运行依赖按上述步骤准备。

《NoSQL 非关系型数据库》课程 · 两天小组作业。
Spring Boot + Spring Data Redis + Spring Data MongoDB，不用 MySQL，也没有前端页面。

- 后端只有 **10 个 Java 文件**：`App` / `R` / `Cfg` + `M0`—`M6`，一个模块一个类
- 一个人一个模块一个文件，讲的时候打开自己的类就能说清
- 运行环境全部内置在 `env/`：JDK 17、Maven 3.9.6、离线依赖、Redis 3.0、MongoDB 4.0

## 一、跑起来

1. 双击 **一键启动环境.bat**：找 JDK → 起 Redis → 起 Mongo → 打包 → 起应用 → 轮询 `/m0/health`
2. 看到「环境已就绪」即可，接口在 `http://localhost:8080`
3. 双击 **演示脚本.bat**：按顺序把五个模块跑一遍（每步按任意键）
4. 演示结束双击 **停止环境.bat**

预置账号：`linxiaoman` / `123456`（6 个用户密码都一样）。

> 端口：应用 8080、Redis 6379、MongoDB 27017；被占用时脚本自动顺延并提示。
> `target` 删了也能启动，脚本会用内置 Maven 离线重建（约 10 秒，不联网）。

## 二、文件分工

| 文件 | 模块 | 内容 |
|------|------|------|
| `App.java` | M0 | 启动类 + 全局异常处理 |
| `R.java` | M0 | 统一返回 `code/msg/data`，业务异常 `BizError` |
| `Cfg.java` | M0 | 启动建索引、空库灌演示数据 |
| `M0.java` | M0 | `GET /m0/health` 环境自检 |
| `M1.java` | M1 | 验证码、注册、登录、档案查询 |
| `M2.java` | M2 | 打分匹配 + Hash 缓存 |
| `M3.java` | M3 | 报名、候补、取消递补 |
| `M4.java` | M4 | 点赞、计数、日榜/周榜 |
| `M5.java` | M5（加分） | 评论、回复、聚合统计、共同兴趣 |
| `M6.java` | M6（加分） | 详情缓存、改后失效、防重复提交 |

## 三、接口

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/m0/health` | Redis / Mongo 连通性 + 数据量 |
| POST | `/m1/captcha?phone=` | 发验证码，60 秒限流，验证码 300 秒有效 |
| POST | `/m1/register` | 请求体 JSON：username / password / nickname / phone / captcha / buddyType / tags |
| POST | `/m1/login` | 请求体 JSON：username / password，返回 token（2 小时） |
| GET | `/m1/me?token=` | token 换档案 |
| GET | `/m1/users?type=&minAge=&maxAge=&tag=` | 多条件查询 |
| GET | `/m2/match?userId=&type=` | 配对，返回 `cached` 与 `remainTtl` |
| POST | `/m3/{id}/signup?userId=` | 报名；满员进候补，返回位次 |
| POST | `/m3/{id}/cancel?userId=` | 取消；有人候补就自动递补 |
| GET | `/m3/{id}` | 活动详情 + 当前候补队列 |
| POST | `/m4/like?activityId=&userId=` | 点赞；重复返回 409 |
| GET | `/m4/rank?period=day&topN=5` | 日榜 / 周榜 |
| GET | `/m4/like/status?activityId=&userId=` | 是否点过赞 |
| POST | `/m5/comments` | 请求体 JSON：activityId / userId / content / rating |
| POST | `/m5/comments/{id}/reply` | 回复，$push 进内嵌数组 |
| GET | `/m5/comments?activityId=` | 评论树 |
| GET | `/m5/comments/stats?activityId=` | 聚合：条数与平均分 |
| GET | `/m5/tags/common?userA=&userB=` | SINTER 共同兴趣 |
| GET | `/m6/activities/{id}/detail` | 详情，第一次回源、第二次命中 |
| PUT | `/m6/activities/{id}/detail` | 改详情并删缓存 |
| POST | `/m6/activities/{id}/submit?userId=` | 10 秒防重复提交 |

## 四、数据放在哪

MongoDB 集合：`party_users`、`party_activities`、`party_signups`、`party_likes`、`party_comments`、`party_matches`。
文档 `_id` 用可读字符串（u1…u6 / a1…a3），方便终端里直接查。

Redis 键统一 `dazi:模块:对象:标识`：

| 键 | 类型 | 用途 |
|----|------|------|
| `dazi:m1:captcha:{phone}` | String 300s | 验证码 |
| `dazi:m1:captcha:limit:{phone}` | String 60s | 发送限流 |
| `dazi:m1:token:{token}` | String 7200s | 登录令牌 |
| `dazi:m2:match:{userId}:{type}` | Hash 600s | 匹配结果缓存 |
| `dazi:m3:waitlist:{id}` | List | 候补队列 |
| `dazi:m4:like:users:{id}` | Set | 点赞去重 |
| `dazi:m4:like:count:{id}` | String | 点赞计数 |
| `dazi:m4:heat:day:{yyyyMMdd}` | ZSet | 日榜 |
| `dazi:m4:heat:week:{yyyy-Www}` | ZSet | 周榜 |
| `dazi:m5:tags:user:{userId}` | Set | 兴趣标签，SINTER 求交集 |
| `dazi:m6:detail:{id}` | Hash 300s | 活动详情缓存 |
| `dazi:m6:lock:submit:{userId}:{id}` | String 10s | 防重复提交锁 |

匹配缓存的 `type` 用英文代号（study / sport / game），避免中文键在 cmd 里乱码。

## 五、提交前清理

删掉：`logs/`、`env/mongodb/data/*`、`env/redis/dump.rdb`、`env/redis/appendonly.aof`、`target/`。
**不要删** `env/jdk`、`env/maven`、`env/m2`，否则换机器无法离线构建。

## 六、已知不足

- 密码只做 SHA-256，没加盐；生产应换 BCrypt
- Redis 与 MongoDB 都是单机，没有副本 / 哨兵
- 接口没有统一鉴权拦截器，token 走参数传递
