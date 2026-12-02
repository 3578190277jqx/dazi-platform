package com.gsxy.dazi;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M2 搭子匹配与缓存。
 *
 * <p>打分为规则加权：共同标签 60、共同时段 25、同学院 10、年龄接近 5。
 * 结果写进 Redis Hash，key 带上用户和搭子类型，600 秒过期。
 */
@RestController
@RequestMapping("/m2")
public class M2 {

    private static final int CACHE_TTL = 600;
    private static final int LIMIT = 10;

    private final StringRedisTemplate redis;
    private final MongoTemplate mongo;
    private final ObjectMapper json;

    public M2(StringRedisTemplate redis, MongoTemplate mongo, ObjectMapper json) {
        this.redis = redis;
        this.mongo = mongo;
        this.json = json;
    }

    @GetMapping("/match")
    public R match(@RequestParam String userId,
                   @RequestParam(defaultValue = "学习") String type) throws Exception {
        String key = "dazi:m2:match:" + userId + ":" + typeCode(type);
        Map<String, Object> data = new LinkedHashMap<String, Object>();

        // ① 先看缓存：Hash 的 field 是候选人 ID，value 是打分结果
        Map<Object, Object> cached = redis.opsForHash().entries(key);
        if (!cached.isEmpty()) {
            List<Object> list = new ArrayList<Object>();
            for (Object v : cached.values()) {
                list.add(json.readValue(String.valueOf(v), Map.class));
            }
            data.put("cached", true);
            data.put("remainTtl", redis.getExpire(key));
            data.put("list", list);
            return R.ok(data);
        }

        // ② 未命中：查同类型的候选人，逐个打分
        Document me = mongo.findById(userId, Document.class, "party_users");
        if (me == null) {
            throw new BizError(404, "用户不存在");
        }
        Query query = Query.query(Criteria.where("buddyType").is(type).and("_id").ne(userId));
        List<Document> candidates = mongo.find(query, Document.class, "party_users");
        List<Map<String, Object>> scored = new ArrayList<Map<String, Object>>();
        for (Document candidate : candidates) {
            Map<String, Object> item = score(me, candidate);
            if (item != null) {
                scored.add(item);
            }
        }
        scored.sort((a, b) -> ((Integer) b.get("score")) - ((Integer) a.get("score")));
        if (scored.size() > LIMIT) {
            scored = new ArrayList<Map<String, Object>>(scored.subList(0, LIMIT));
        }

        // ③ 回写缓存并记录一次匹配历史
        for (Map<String, Object> item : scored) {
            redis.opsForHash().put(key, String.valueOf(item.get("userId")), json.writeValueAsString(item));
            mongo.insert(new Document("userId", userId)
                    .append("targetUserId", item.get("userId"))
                    .append("buddyType", type)
                    .append("score", item.get("score")), "party_matches");
        }
        redis.expire(key, Duration.ofSeconds(CACHE_TTL));

        data.put("cached", false);
        data.put("remainTtl", CACHE_TTL);
        data.put("list", scored);
        return R.ok(data);
    }

    /** 缓存键里用英文代号，避免中文键在终端里乱码，也方便 grep */
    private static String typeCode(String buddyType) {
        if ("学习".equals(buddyType)) {
            return "study";
        }
        if ("运动".equals(buddyType)) {
            return "sport";
        }
        if ("游戏".equals(buddyType)) {
            return "game";
        }
        return "other";
    }

    /** 打分规则：两个人都没有交集就返回 null，不拿低分凑数 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> score(Document me, Document other) {
        List<String> myTags = (List<String>) me.get("tags");
        List<String> otherTags = (List<String>) other.get("tags");
        List<String> commonTags = common(myTags, otherTags);

        List<String> myTimes = (List<String>) me.get("times");
        List<String> otherTimes = (List<String>) other.get("times");
        List<String> commonTimes = common(myTimes, otherTimes);

        if (commonTags.isEmpty() && commonTimes.isEmpty()) {
            return null;
        }
        int score = Math.min(commonTags.size() * 25, 60) + Math.min(commonTimes.size() * 15, 25);
        if (me.getString("college") != null && me.getString("college").equals(other.getString("college"))) {
            score += 10;
        }
        Integer a = me.getInteger("age");
        Integer b = other.getInteger("age");
        if (a != null && b != null && Math.abs(a - b) <= 2) {
            score += 5;
        }

        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("userId", other.getString("_id"));
        item.put("nickname", other.getString("nickname"));
        item.put("college", other.getString("college"));
        item.put("score", score);
        item.put("commonTags", commonTags);
        item.put("commonTimes", commonTimes);
        return item;
    }

    private static List<String> common(List<String> a, List<String> b) {
        List<String> result = new ArrayList<String>();
        if (a == null || b == null) {
            return result;
        }
        for (String s : a) {
            if (b.contains(s) && !result.contains(s)) {
                result.add(s);
            }
        }
        return result;
    }
}
