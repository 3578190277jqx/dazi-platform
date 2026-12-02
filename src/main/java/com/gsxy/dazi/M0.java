package com.gsxy.dazi;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * M0：公共基础。只有一个自检接口，用来确认 Redis 和 MongoDB 都连得上。
 */
@RestController
@RequestMapping("/m0")
public class M0 {

    private final StringRedisTemplate redis;
    private final MongoTemplate mongo;

    public M0(StringRedisTemplate redis, MongoTemplate mongo) {
        this.redis = redis;
        this.mongo = mongo;
    }

    @GetMapping("/health")
    public R health() {
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("redis", redis.execute((RedisCallback<String>) c -> c.ping()));
        data.put("mongo", mongo.getDb().getName());
        data.put("users", mongo.getCollection("party_users").countDocuments());
        data.put("activities", mongo.getCollection("party_activities").countDocuments());
        Set<String> keys = redis.keys("dazi:*");
        data.put("keyCount", keys == null ? 0 : keys.size());
        return R.ok(data);
    }
}
