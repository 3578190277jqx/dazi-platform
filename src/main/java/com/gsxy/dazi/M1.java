package com.gsxy.dazi;

import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * M1 用户与搭子档案。
 *
 * <p>Redis 只做三件事：验证码、发送频率限制、登录令牌，全部是 String + TTL。
 * 用户档案本身存 MongoDB，查询走复合索引。
 */
@RestController
@RequestMapping("/m1")
public class M1 {

    private static final int CAPTCHA_TTL = 300;
    private static final int SEND_LIMIT = 60;
    private static final int TOKEN_TTL = 7200;
    private static final int MAX_FAIL = 5;

    private final StringRedisTemplate redis;
    private final MongoTemplate mongo;

    public M1(StringRedisTemplate redis, MongoTemplate mongo) {
        this.redis = redis;
        this.mongo = mongo;
    }

    /** 发验证码：SETNX 做 60 秒限流，写入的验证码 300 秒过期 */
    @PostMapping("/captcha")
    public R captcha(@RequestParam String phone) {
        Boolean first = redis.opsForValue()
                .setIfAbsent("dazi:m1:captcha:limit:" + phone, "1", Duration.ofSeconds(SEND_LIMIT));
        if (!Boolean.TRUE.equals(first)) {
            throw new BizError(429, "60 秒内已经发过验证码，请稍后再试");
        }
        String code = String.format("%06d", new Random().nextInt(1000000));
        redis.opsForValue().set("dazi:m1:captcha:" + phone, code, Duration.ofSeconds(CAPTCHA_TTL));
        return R.ok(single("code", code, "ttl", CAPTCHA_TTL));
    }

    /** 注册：先校验 Redis 里的验证码，再写入 party_users */
    @PostMapping("/register")
    public R register(@RequestBody Map<String, Object> body) {
        String phone = text(body, "phone");
        String saved = redis.opsForValue().get("dazi:m1:captcha:" + phone);
        if (saved == null || !saved.equals(text(body, "captcha"))) {
            throw new BizError(400, "验证码错误或已过期");
        }
        String username = text(body, "username");
        if (mongo.exists(Query.query(Criteria.where("username").is(username)), "party_users")) {
            throw new BizError(409, "用户名已存在");
        }
        List<String> tags = new ArrayList<String>();
        Object raw = body.get("tags");
        if (raw instanceof List) {
            for (Object t : (List<?>) raw) {
                tags.add(String.valueOf(t));
            }
        }
        Document user = new Document("_id", "u" + UUID.randomUUID().toString().substring(0, 6))
                .append("username", username)
                .append("password", Cfg.sha256(text(body, "password")))
                .append("nickname", text(body, "nickname"))
                .append("buddyType", text(body, "buddyType"))
                .append("age", number(body, "age", 20))
                .append("college", text(body, "college"))
                .append("tags", tags)
                .append("times", Arrays.asList("周一:晚上"))
                .append("activeScore", 60);
        mongo.insert(user, "party_users");
        redis.delete("dazi:m1:captcha:" + phone);
        return R.ok(clean(user));
    }

    /** 登录：密码错就累加失败次数，5 次锁 5 分钟；成功发 token */
    @PostMapping("/login")
    public R login(@RequestBody Map<String, Object> body) {
        String username = text(body, "username");
        Document user = mongo.findOne(Query.query(Criteria.where("username").is(username)),
                Document.class, "party_users");
        if (user == null || !Cfg.sha256(text(body, "password")).equals(user.getString("password"))) {
            String failKey = "dazi:m1:login:fail:" + username;
            Long fail = redis.opsForValue().increment(failKey);
            redis.expire(failKey, Duration.ofSeconds(300));
            if (fail != null && fail >= MAX_FAIL) {
                throw new BizError(423, "连续失败 " + fail + " 次，账号锁定 5 分钟");
            }
            throw new BizError(401, "用户名或密码错误");
        }
        redis.delete("dazi:m1:login:fail:" + username);
        String token = UUID.randomUUID().toString().replace("-", "");
        redis.opsForValue().set("dazi:m1:token:" + token, user.getString("_id"), Duration.ofSeconds(TOKEN_TTL));
        redis.opsForValue().set("dazi:m1:token:user:" + user.getString("_id"), token, Duration.ofSeconds(TOKEN_TTL));
        return R.ok(single("token", token, "ttl", TOKEN_TTL, "user", clean(user)));
    }

    /** 用 token 换档案：一条 GET，演示登录态完全不落库 */
    @GetMapping("/me")
    public R me(@RequestParam String token) {
        String userId = redis.opsForValue().get("dazi:m1:token:" + token);
        if (userId == null) {
            throw new BizError(401, "token 无效或已过期");
        }
        Document user = mongo.findById(userId, Document.class, "party_users");
        return R.ok(clean(user));
    }

    /** 多条件查询：类型等值 + 年龄区间 + 标签，按活跃度倒序 */
    @GetMapping("/users")
    public R users(@RequestParam(required = false) String type,
                   @RequestParam(defaultValue = "0") int minAge,
                   @RequestParam(defaultValue = "0") int maxAge,
                   @RequestParam(required = false) String tag) {
        List<Criteria> list = new ArrayList<Criteria>();
        if (type != null && !type.isEmpty()) {
            list.add(Criteria.where("buddyType").is(type));
        }
        if (minAge > 0) {
            list.add(Criteria.where("age").gte(minAge));
        }
        if (maxAge > 0) {
            list.add(Criteria.where("age").lte(maxAge));
        }
        if (tag != null && !tag.isEmpty()) {
            list.add(Criteria.where("tags").is(tag));
        }
        Query query = new Query();
        if (!list.isEmpty()) {
            query.addCriteria(new Criteria().andOperator(list.toArray(new Criteria[0])));
        }
        query.with(Sort.by(Sort.Direction.DESC, "activeScore")).limit(20);
        List<Document> users = mongo.find(query, Document.class, "party_users");
        for (Document u : users) {
            u.remove("password");
        }
        return R.ok(users);
    }

    /** 返回前去掉密码摘要，接口不吐敏感字段 */
    private static Document clean(Document user) {
        if (user != null) {
            user.remove("password");
        }
        return user;
    }

    private static String text(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    private static int number(Map<String, Object> body, String key, int def) {
        Object v = body.get(key);
        return v == null ? def : Integer.parseInt(String.valueOf(v));
    }

    private static Map<String, Object> single(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }
}
