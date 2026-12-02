package com.gsxy.dazi;

import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * M5 活动评论与标签统计：一条主评论内嵌回复数组，统计走聚合管道，
 * 共同兴趣用 Redis Set 求交集。
 */
@RestController
@RequestMapping("/m5")
public class M5 {

    private final StringRedisTemplate redis;
    private final MongoTemplate mongo;

    public M5(StringRedisTemplate redis, MongoTemplate mongo) {
        this.redis = redis;
        this.mongo = mongo;
    }

    /** 发主评论：replies 一开始就是空数组，后续只往里 push */
    @PostMapping("/comments")
    public R add(@RequestBody Map<String, Object> body) {
        Document comment = new Document("activityId", text(body, "activityId"))
                .append("userId", text(body, "userId"))
                .append("content", text(body, "content"))
                .append("rating", number(body, "rating", 5))
                .append("replies", new ArrayList<Document>());
        mongo.insert(comment, "party_comments");
        mongo.updateFirst(Query.query(Criteria.where("_id").is(text(body, "activityId"))),
                new Update().inc("commentCount", 1), "party_activities");
        return R.ok(comment);
    }

    /** 回复：$push 追加到内嵌数组，一条文档就是一棵评论树 */
    @PostMapping("/comments/{id}/reply")
    public R reply(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Document reply = new Document("userId", text(body, "userId"))
                .append("content", text(body, "content"));
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                new Update().push("replies", reply), "party_comments");
        return R.ok(reply);
    }

    @GetMapping("/comments")
    public R list(@RequestParam String activityId) {
        Query query = Query.query(Criteria.where("activityId").is(activityId))
                .with(Sort.by(Sort.Direction.DESC, "_id"));
        return R.ok(mongo.find(query, Document.class, "party_comments"));
    }

    /** 聚合：$match 筛活动，$group 一次算出条数与平均分 */
    @GetMapping("/comments/stats")
    public R stats(@RequestParam String activityId) {
        Aggregation agg = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("activityId").is(activityId)),
                Aggregation.group().count().as("count").avg("rating").as("avgRating"));
        Document stats = mongo.aggregate(agg, "party_comments", Document.class).getUniqueMappedResult();
        return R.ok(stats == null ? new Document("count", 0).append("avgRating", 0) : stats);
    }

    /** 共同兴趣：两个 Set 直接 SINTER，服务端算完只回交集 */
    @GetMapping("/tags/common")
    public R common(@RequestParam String userA, @RequestParam String userB) {
        Set<String> tagsA = redis.opsForSet().members("dazi:m5:tags:user:" + userA);
        Set<String> tagsB = redis.opsForSet().members("dazi:m5:tags:user:" + userB);
        Set<String> common = redis.opsForSet().intersect(
                "dazi:m5:tags:user:" + userA, "dazi:m5:tags:user:" + userB);
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("tagsA", tagsA);
        data.put("tagsB", tagsB);
        data.put("common", common);
        return R.ok(data);
    }

    private static String text(Map<String, Object> body, String key) {
        return String.valueOf(body.get(key));
    }

    private static int number(Map<String, Object> body, String key, int def) {
        Object v = body.get(key);
        return v == null ? def : Integer.parseInt(String.valueOf(v));
    }
}
