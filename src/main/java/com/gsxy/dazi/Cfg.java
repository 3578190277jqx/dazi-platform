package com.gsxy.dazi;

import org.bson.Document;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;

/**
 * M0 的基础设施：建索引 + 灌演示数据。
 *
 * <p>索引建一次就够，重复执行不会报错；数据只在集合为空时写入，
 * 所以反复重启也不会重复灌数据。
 */
@Component
public class Cfg implements ApplicationRunner {

    private final MongoTemplate mongo;
    private final StringRedisTemplate redis;

    public Cfg(MongoTemplate mongo, StringRedisTemplate redis) {
        this.mongo = mongo;
        this.redis = redis;
    }

    @Override
    public void run(ApplicationArguments args) {
        // 1. 索引：唯一索引负责兜底，复合索引负责查询
        mongo.indexOps("party_users").ensureIndex(new Index().on("username", Sort.Direction.ASC).unique());
        mongo.indexOps("party_users").ensureIndex(new Index().on("buddyType", Sort.Direction.ASC).on("age", Sort.Direction.ASC));
        mongo.indexOps("party_users").ensureIndex(new Index().on("tags", Sort.Direction.ASC));
        mongo.indexOps("party_activities").ensureIndex(new Index().on("status", Sort.Direction.ASC));
        mongo.indexOps("party_signups").ensureIndex(
                new Index().on("activityId", Sort.Direction.ASC).on("userId", Sort.Direction.ASC).unique());
        mongo.indexOps("party_likes").ensureIndex(
                new Index().on("activityId", Sort.Direction.ASC).on("userId", Sort.Direction.ASC).unique());
        mongo.indexOps("party_comments").ensureIndex(
                new Index().on("activityId", Sort.Direction.ASC));

        // 2. 演示数据：只在完全没有用户时写一次
        if (mongo.getCollection("party_users").countDocuments() == 0) {
            seedUsers();
            seedActivities();
            seedSignups();
            seedLikes();
            seedComments();
            System.out.println("[M0] 演示数据初始化完成：6 位用户 / 3 场活动 / 2 条评论");
        }
    }

    private void seedUsers() {
        insertUser("u1", "linxiaoman", "林小满", "学习", 21, "信息工程学院",
                new String[]{"考研", "自习", "英语"}, new String[]{"周一:晚上", "周四:晚上"}, 88);
        insertUser("u2", "zhouyiran", "周亦然", "学习", 20, "信息工程学院",
                new String[]{"考研", "自习", "跑步"}, new String[]{"周四:晚上", "周六:上午"}, 76);
        insertUser("u3", "xuzheng", "许清和", "运动", 22, "体育学院",
                new String[]{"羽毛球", "篮球"}, new String[]{"周二:下午", "周六:上午"}, 91);
        insertUser("u4", "wenyanyan", "温言", "学习", 19, "外国语学院",
                new String[]{"英语", "读书会"}, new String[]{"周二:晚上"}, 70);
        insertUser("u5", "jiangyue", "江月", "运动", 21, "艺术学院",
                new String[]{"羽毛球", "摄影"}, new String[]{"周六:上午", "周日:下午"}, 64);
        insertUser("u6", "chenmo", "陈默", "游戏", 20, "计算机学院",
                new String[]{"开黑", "桌游"}, new String[]{"周五:晚上"}, 58);
    }

    private void insertUser(String id, String username, String nickname, String buddyType, int age,
                            String college, String[] tags, String[] times, int activeScore) {
        mongo.insert(new Document("_id", id)
                .append("username", username)
                .append("password", sha256("123456"))
                .append("nickname", nickname)
                .append("buddyType", buddyType)
                .append("age", age)
                .append("college", college)
                .append("tags", Arrays.asList(tags))
                .append("times", Arrays.asList(times))
                .append("activeScore", activeScore), "party_users");
    }

    private void seedActivities() {
        insertActivity("a1", "图书馆三楼自习局", "学习", "图书馆三楼自习区", "2026-11-20 19:00", 4, 4, "FULL");
        insertActivity("a2", "羽毛球双打约战", "运动", "体育馆 2 号场", "2026-11-21 15:00", 6, 2, "OPEN");
        insertActivity("a3", "英语角自由聊", "学习", "外语楼中庭", "2026-11-22 19:30", 8, 3, "OPEN");
    }

    private void insertActivity(String id, String title, String type, String place,
                                String startTime, int capacity, int enrolled, String status) {
        mongo.insert(new Document("_id", id)
                .append("title", title)
                .append("type", type)
                .append("place", place)
                .append("startTime", startTime)
                .append("capacity", capacity)
                .append("enrolled", enrolled)
                .append("status", status)
                .append("waitlistCount", 0)
                .append("likeCount", 0), "party_activities");
    }

    /** 预置报名记录：a1 满员、a2 与 a3 还有名额，演示时可以直接报名或进候补 */
    private void seedSignups() {
        insertSignup("a1", "u1", "ENROLLED", null);
        insertSignup("a1", "u2", "ENROLLED", null);
        insertSignup("a1", "u3", "ENROLLED", null);
        insertSignup("a1", "u4", "ENROLLED", null);
        insertSignup("a2", "u1", "ENROLLED", null);
        insertSignup("a2", "u2", "ENROLLED", null);
        insertSignup("a3", "u1", "ENROLLED", null);
        insertSignup("a3", "u2", "ENROLLED", null);
        insertSignup("a3", "u3", "ENROLLED", null);
    }

    private void insertSignup(String activityId, String userId, String status, Integer position) {
        Document d = new Document("activityId", activityId)
                .append("userId", userId)
                .append("status", status);
        if (position != null) {
            d.append("position", position);
        }
        mongo.insert(d, "party_signups");
    }

    /** 预置两条带回复的评论，M5 的聚合统计直接有数 */
    private void seedComments() {
        Document first = new Document("activityId", "a1").append("userId", "u2")
                .append("content", "自习氛围很好，下次还来").append("rating", 5)
                .append("replies", Arrays.asList(
                        new Document("userId", "u5").append("content", "下周还组吗？我想跟"),
                        new Document("userId", "u3").append("content", "四楼空调冷，记得带外套")));
        mongo.insert(first, "party_comments");
        Document second = new Document("activityId", "a2").append("userId", "u5")
                .append("content", "球拍自带，场地很干净").append("rating", 4)
                .append("replies", new java.util.ArrayList<Document>());
        mongo.insert(second, "party_comments");
        mongo.updateFirst(Query.query(Criteria.where("_id").is("a1")),
                new Update().set("commentCount", 1), "party_activities");
        mongo.updateFirst(Query.query(Criteria.where("_id").is("a2")),
                new Update().set("commentCount", 1), "party_activities");
    }

    /** 预置一点热度和点赞，方便一进页面就能看到榜单 */
    private void seedLikes() {
        String day = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        redis.opsForZSet().add("dazi:m4:heat:day:" + day, "a2", 5);
        redis.opsForZSet().add("dazi:m4:heat:day:" + day, "a3", 3);
        redis.opsForZSet().add("dazi:m4:heat:day:" + day, "a1", 1);
        redis.opsForValue().set("dazi:m4:like:count:a2", "3");
        redis.opsForSet().add("dazi:m4:like:users:a2", "u1", "u2", "u3");
        mongo.updateFirst(Query.query(Criteria.where("_id").is("a2")),
                new Update().set("likeCount", 3), "party_activities");

        // 用户兴趣标签同步成 Redis Set，M5 的共同兴趣直接 SINTER
        for (Document user : mongo.find(new Query(), Document.class, "party_users")) {
            java.util.List<?> tags = (java.util.List<?>) user.get("tags");
            redis.opsForSet().add("dazi:m5:tags:user:" + user.getString("_id"), tags.toArray(new String[0]));
        }
    }

    /** 密码用 SHA-256 摘要保存，不存明文；演示项目不引入 BCrypt 依赖 */
    public static String sha256(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
