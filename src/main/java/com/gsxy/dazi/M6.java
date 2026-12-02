package com.gsxy.dazi;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * M6 活动详情缓存与防重复提交（加分项）。
 *
 * <p>详情放 Redis Hash 缓存 300 秒，改详情先写库再删缓存；
 * 提交用 SET NX EX 抢一把 10 秒的锁，10 秒内重复提交直接 429。
 */
@RestController
@RequestMapping("/m6")
public class M6 {

    private static final int DETAIL_TTL = 300;
    private static final int LOCK_TTL = 10;

    private final StringRedisTemplate redis;
    private final MongoTemplate mongo;

    public M6(StringRedisTemplate redis, MongoTemplate mongo) {
        this.redis = redis;
        this.mongo = mongo;
    }

    /** 第一次回源查库并写缓存，第二次直接读 Hash */
    @GetMapping("/activities/{id}/detail")
    public R detail(@PathVariable String id) {
        String key = "dazi:m6:detail:" + id;
        Map<Object, Object> cached = redis.opsForHash().entries(key);
        if (!cached.isEmpty()) {
            return R.ok(wrap(cached, true, redis.getExpire(key)));
        }
        Document activity = mongo.findById(id, Document.class, "party_activities");
        if (activity == null) {
            throw new BizError(404, "活动不存在");
        }
        Map<String, String> detail = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Object> e : activity.entrySet()) {
            detail.put(e.getKey(), String.valueOf(e.getValue()));
        }
        redis.opsForHash().putAll(key, detail);
        redis.expire(key, Duration.ofSeconds(DETAIL_TTL));
        return R.ok(wrap(detail, false, (long) DETAIL_TTL));
    }

    /** 改详情：先写库，再删缓存，下次读自然回源 */
    @PutMapping("/activities/{id}/detail")
    public R update(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Update update = new Update();
        if (body.containsKey("place")) {
            update.set("place", body.get("place"));
        }
        if (body.containsKey("description")) {
            update.set("description", body.get("description"));
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), update, "party_activities");
        redis.delete("dazi:m6:detail:" + id);
        return R.ok("已更新，缓存已删除");
    }

    /** 防重复提交：key 10 秒内只允许存在一次 */
    @PostMapping("/activities/{id}/submit")
    public R submit(@PathVariable String id, @RequestParam String userId) {
        Boolean first = redis.opsForValue().setIfAbsent(
                "dazi:m6:lock:submit:" + userId + ":" + id, "1", Duration.ofSeconds(LOCK_TTL));
        if (!Boolean.TRUE.equals(first)) {
            throw new BizError(429, "10 秒内重复提交，请稍后再试");
        }
        return R.ok("提交成功，锁 " + LOCK_TTL + " 秒后自动释放");
    }

    private static Map<String, Object> wrap(Map<?, ?> detail, boolean cached, Long ttl) {
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("cached", cached);
        data.put("ttl", ttl);
        data.put("detail", detail);
        return data;
    }
}
