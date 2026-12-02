package com.gsxy.dazi;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * M4 点赞与热度榜。
 *
 * <p>一次点赞写三种结构：Set 去重、String 计数、ZSet 排行；
 * 明细同时落 MongoDB，Redis 丢了也能按明细重建。
 */
@RestController
@RequestMapping("/m4")
public class M4 {

    private final StringRedisTemplate redis;
    private final MongoTemplate mongo;

    public M4(StringRedisTemplate redis, MongoTemplate mongo) {
        this.redis = redis;
        this.mongo = mongo;
    }

    @PostMapping("/like")
    public R like(@RequestParam String activityId, @RequestParam String userId) {
        Long added = redis.opsForSet().add("dazi:m4:like:users:" + activityId, userId);
        if (added == null || added == 0L) {
            throw new BizError(409, "已经点过赞了");
        }
        Long count = redis.opsForValue().increment("dazi:m4:like:count:" + activityId);
        redis.opsForZSet().incrementScore(dayKey(), activityId, 1);
        redis.opsForZSet().incrementScore(weekKey(), activityId, 1);
        mongo.insert(new Document("activityId", activityId).append("userId", userId), "party_likes");
        mongo.updateFirst(Query.query(Criteria.where("_id").is(activityId)),
                new Update().inc("likeCount", 1), "party_activities");

        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("activityId", activityId);
        data.put("likeCount", count);
        data.put("message", "点赞成功");
        return R.ok(data);
    }

    /** 榜单：ZREVRANGE 拿 ID 和分数，再回 MongoDB 补标题 */
    @GetMapping("/rank")
    public R rank(@RequestParam(defaultValue = "day") String period,
                  @RequestParam(defaultValue = "5") int topN) {
        String key = "week".equals(period) ? weekKey() : dayKey();
        Set<ZSetOperations.TypedTuple<String>> tuples = redis.opsForZSet().reverseRangeWithScores(key, 0, topN - 1);
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        if (tuples != null) {
            for (ZSetOperations.TypedTuple<String> tuple : tuples) {
                Document activity = mongo.findById(tuple.getValue(), Document.class, "party_activities");
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("activityId", tuple.getValue());
                item.put("title", activity == null ? "-" : activity.getString("title"));
                item.put("heat", tuple.getScore());
                list.add(item);
            }
        }
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("period", period);
        data.put("key", key);
        data.put("list", list);
        return R.ok(data);
    }

    @GetMapping("/like/status")
    public R status(@RequestParam String activityId, @RequestParam String userId) {
        Boolean liked = redis.opsForSet().isMember("dazi:m4:like:users:" + activityId, userId);
        String count = redis.opsForValue().get("dazi:m4:like:count:" + activityId);
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("liked", Boolean.TRUE.equals(liked));
        data.put("likeCount", count == null ? "0" : count);
        return R.ok(data);
    }

    private static String dayKey() {
        return "dazi:m4:heat:day:" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
    }

    /** 周榜用 ISO 周编号，跨年也不会把同一周拆开 */
    private static String weekKey() {
        LocalDate today = LocalDate.now();
        int year = today.get(WeekFields.ISO.weekBasedYear());
        int week = today.get(WeekFields.ISO.weekOfWeekBasedYear());
        return "dazi:m4:heat:week:" + year + "-W" + (week < 10 ? "0" + week : String.valueOf(week));
    }
}
