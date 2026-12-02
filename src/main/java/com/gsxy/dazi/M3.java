package com.gsxy.dazi;

import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M3 组局报名与候补。
 *
 * <p>名额扣减用一条带条件的原子更新，靠 modifiedCount 判断有没有抢到；
 * 满了就进 Redis List 候补，取消时 LPOP 队首自动递补。
 */
@RestController
@RequestMapping("/m3")
public class M3 {

    private final StringRedisTemplate redis;
    private final MongoTemplate mongo;

    public M3(StringRedisTemplate redis, MongoTemplate mongo) {
        this.redis = redis;
        this.mongo = mongo;
    }

    @PostMapping("/{id}/signup")
    public R signup(@PathVariable String id, @RequestParam String userId) {
        Document activity = mongo.findById(id, Document.class, "party_activities");
        if (activity == null) {
            throw new BizError(404, "活动不存在");
        }
        boolean joined = mongo.exists(Query.query(Criteria.where("activityId").is(id)
                .and("userId").is(userId).and("status").in("ENROLLED", "WAITLIST")), "party_signups");
        if (joined) {
            throw new BizError(409, "已经报名或已在候补中");
        }

        int capacity = activity.getInteger("capacity", 0);
        // 关键一行：enrolled < capacity 时才 +1，两个人同时点也只有一个能改成功
        Query query = Query.query(Criteria.where("_id").is(id).and("enrolled").lt(capacity));
        UpdateResult result = mongo.updateFirst(query, new Update().inc("enrolled", 1), "party_activities");

        Map<String, Object> data = new LinkedHashMap<String, Object>();
        if (result.getModifiedCount() > 0) {
            Document latest = mongo.findById(id, Document.class, "party_activities");
            if (latest.getInteger("enrolled", 0) >= capacity) {
                mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                        new Update().set("status", "FULL"), "party_activities");
            }
            mongo.insert(new Document("activityId", id).append("userId", userId).append("status", "ENROLLED"),
                    "party_signups");
            data.put("status", "ENROLLED");
            data.put("message", "报名成功");
            return R.ok(data);
        }

        // 名额已满：Set 去重 + List 排队，位次就是 LLEN
        redis.opsForSet().add("dazi:m3:waitlist:users:" + id, userId);
        redis.opsForList().rightPush("dazi:m3:waitlist:" + id, userId);
        Long position = redis.opsForList().size("dazi:m3:waitlist:" + id);
        mongo.insert(new Document("activityId", id).append("userId", userId)
                .append("status", "WAITLIST").append("position", position), "party_signups");
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                new Update().inc("waitlistCount", 1), "party_activities");
        data.put("status", "WAITLIST");
        data.put("position", position);
        data.put("message", "名额已满，已进入候补队列");
        return R.ok(data);
    }

    @PostMapping("/{id}/cancel")
    public R cancel(@PathVariable String id, @RequestParam String userId) {
        Document signup = mongo.findOne(Query.query(Criteria.where("activityId").is(id)
                .and("userId").is(userId).and("status").in("ENROLLED", "WAITLIST")), Document.class, "party_signups");
        if (signup == null) {
            throw new BizError(404, "没有可取消的报名记录");
        }
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        mongo.updateFirst(Query.query(Criteria.where("_id").is(signup.get("_id"))),
                new Update().set("status", "CANCELED"), "party_signups");

        if ("WAITLIST".equals(signup.getString("status"))) {
            redis.opsForList().remove("dazi:m3:waitlist:" + id, 0, userId);
            redis.opsForSet().remove("dazi:m3:waitlist:users:" + id, userId);
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                    new Update().inc("waitlistCount", -1), "party_activities");
            data.put("message", "已退出候补");
            return R.ok(data);
        }

        // 已报名的人取消：先还名额，再把队首候补拉进来
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                new Update().inc("enrolled", -1).set("status", "OPEN"), "party_activities");
        String next = redis.opsForList().leftPop("dazi:m3:waitlist:" + id);
        if (next == null) {
            data.put("message", "已取消报名，暂无候补");
            return R.ok(data);
        }
        redis.opsForSet().remove("dazi:m3:waitlist:users:" + id, next);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                new Update().inc("enrolled", 1).inc("waitlistCount", -1), "party_activities");
        mongo.updateFirst(Query.query(Criteria.where("activityId").is(id)
                        .and("userId").is(next).and("status").is("WAITLIST")),
                new Update().set("status", "ENROLLED"), "party_signups");
        Document latest = mongo.findById(id, Document.class, "party_activities");
        if (latest != null && latest.getInteger("enrolled", 0) >= latest.getInteger("capacity", 0)) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                    new Update().set("status", "FULL"), "party_activities");
        }
        data.put("message", "已取消，" + next + " 从候补自动递补");
        data.put("promoted", next);
        return R.ok(data);
    }

    @GetMapping("/{id}")
    public R detail(@PathVariable String id) {
        Document activity = mongo.findById(id, Document.class, "party_activities");
        if (activity == null) {
            throw new BizError(404, "活动不存在");
        }
        List<String> waitlist = redis.opsForList().range("dazi:m3:waitlist:" + id, 0, -1);
        activity.put("waitlist", waitlist);
        return R.ok(activity);
    }
}
