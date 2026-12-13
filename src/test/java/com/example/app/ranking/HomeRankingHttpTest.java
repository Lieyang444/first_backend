package com.example.app.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * change: add-homepage-data-aggregation —— tasks 1.3，读接口 HTTP+H2 集成（D-9 层③）。
 * 沿用 HelloApiHttpTest 风格：@SpringBootTest(RANDOM_PORT) + JDK HttpClient + AssertJ。
 * 数据经 JdbcTemplate 直灌 H2（占位域表 + stats），缓存每例前失效避免跨例污染。
 * 窗口锚定规则锁在此：anchor = min(max(stat_date), T-1)——任务失败时窗口顺延（spec 场景
 * 「任务失败数据顺延」读侧半段；告警打点半段见 CacheAndAlertTest）。
 * views_7d「多 guide 求和 / T 日不纳入 / 跨日分布」三例的 SQL 侧锁也在此（1.2 记偏离）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HomeRankingHttpTest {

    static final ObjectMapper MAPPER = new ObjectMapper();
    static final ZoneId AGG_ZONE = ZoneId.of("Asia/Shanghai");

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RankingCache rankingCache;

    final HttpClient client = HttpClient.newHttpClient();

    static LocalDate today() {
        return LocalDate.now(AGG_ZONE);
    }

    @BeforeEach
    void clearAndPrime() {
        rankingCache.invalidateAll();
        for (String table : List.of("recommend_slots", "page_view_stats", "page_view_events", "guide", "spot", "posts")) {
            jdbc.update("DELETE FROM " + table);
        }
    }

    HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    void insertSpot(long id, String title) {
        jdbc.update("INSERT INTO spot (id, title, cover_url, published_at) VALUES (?, ?, ?, ?)",
                id, title, "https://cdn.example.com/spot-" + id + ".jpg", TimestampNow.now());
        jdbc.update("INSERT INTO guide (id, spot_id, published_at) VALUES (?, ?, ?)",
                1000 + id, id, TimestampNow.now());
    }

    /** spot 关联第 k 个 guide（多 guide 求和用例）。 */
    void insertExtraGuide(long guideId, long spotId) {
        jdbc.update("INSERT INTO guide (id, spot_id, published_at) VALUES (?, ?, ?)",
                guideId, spotId, TimestampNow.now());
    }

    void insertGuideStats(long guideId, int daysAgo, long views) {
        jdbc.update("INSERT INTO page_view_stats (entity_type, entity_id, stat_date, views) VALUES ('guide', ?, ?, ?)",
                guideId, today().minusDays(daysAgo), views);
    }

    void insertPost(long id, String title, long replies) {
        jdbc.update("INSERT INTO posts (id, title, reply_count, published_at) VALUES (?, ?, ?, ?)",
                id, title, replies, TimestampNow.now());
    }

    void insertSlot(long id, String slotKey, String itemType, long itemId, int position, int hoursAgoStart, int hoursAheadEnd) {
        jdbc.update("INSERT INTO recommend_slots (id, page, slot_key, item_type, item_id, position, start_at, end_at, enabled)"
                        + " VALUES (?, 'home', ?, ?, ?, ?, ?, ?, 1)",
                id, slotKey, itemType, itemId, position,
                TimestampNow.hoursAgo(hoursAgoStart), TimestampNow.hoursAgo(-hoursAheadEnd));
    }

    /** java.sql.Timestamp 包装（H2/MySQL DATETIME(3) 通用写入形态）。 */
    static final class TimestampNow {
        static java.sql.Timestamp now() {
            return java.sql.Timestamp.from(Instant.now());
        }

        static java.sql.Timestamp hoursAgo(long hours) {
            return java.sql.Timestamp.from(Instant.now().minusSeconds(hours * 3600));
        }
    }

    JsonNode body(HttpResponse<String> response) {
        try {
            return MAPPER.readTree(response.body());
        } catch (Exception e) {
            throw new AssertionError("响应体不是合法 JSON: " + response.body(), e);
        }
    }

    List<Integer> ranksOf(JsonNode array) {
        List<Integer> ranks = new ArrayList<>();
        array.forEach(item -> ranks.add(item.path("rank").asInt()));
        return ranks;
    }

    // ---------- 默认参数与契约字段 ----------

    @Test
    void topSpots_defaultLimit_returnsRankedContractShape() throws Exception {
        insertSpot(3, "西湖");
        insertGuideStats(1003, 1, 100);
        insertSpot(5, "灵隐寺");
        insertGuideStats(1005, 1, 50);
        insertSpot(7, "断桥");
        insertGuideStats(1007, 1, 50);

        HttpResponse<String> response = get("/api/home/top-spots");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode items = body(response);
        assertThat(items.isArray()).isTrue();
        assertThat(items).hasSize(3);
        assertThat(ranksOf(items)).containsExactly(1, 2, 3);
        // 视图排序 views DESC 同分 id ASC：5 在 7 前
        assertThat(items.get(0).path("spot_id").asText()).isEqualTo("3");
        assertThat(items.get(0).path("spot_id").isTextual())
                .as("spot_id 为字符串（契约 'spot_id': \"88\"）").isTrue();
        assertThat(items.get(1).path("spot_id").asText()).isEqualTo("5");
        assertThat(items.get(0).path("title").asText()).isEqualTo("西湖");
        assertThat(items.get(0).path("cover_url").asText()).startsWith("https://");
        assertThat(items.get(0).path("views_7d").asLong()).isEqualTo(100);
        for (JsonNode item : items) {
            assertThat(item.path("source").asText()).isIn("auto", "editorial");
        }
    }

    // ---------- views_7d 口径三例（SQL 侧） ----------

    @Test
    void views7d_sumsAllGuidesOfSpot_excludesToday_andSpansDays() throws Exception {
        // spot 100：guide 101 跨两日(5+2)、guide 102 单日 7，另有 T 日事件 999 不得计入 → 14
        insertSpot(100, "多攻略景点"); // insertSpot 附带生成 guide 1000+id → guide 1100 挂 spot 100
        insertExtraGuide(1101, 100);   // spot 100 的第二个 guide
        insertGuideStats(1100, 3, 5);
        insertGuideStats(1100, 2, 2);
        insertGuideStats(1101, 1, 7);
        insertGuideStats(1100, 0, 999); // T 日：锚点仍 T-1，此列永不进窗口
        // spot 200：单 guide 1200 浏览 100，稳占第一
        insertSpot(200, "热度景点");
        insertGuideStats(1200, 1, 100);

        JsonNode items = body(get("/api/home/top-spots"));

        assertThat(items).hasSize(2);
        assertThat(items.get(0).path("spot_id").asText()).isEqualTo("200");
        assertThat(items.get(1).path("spot_id").asText()).isEqualTo("100");
        assertThat(items.get(1).path("views_7d").asLong())
                .as("5+2+7=14，跨日求和且 T 日 999 不纳入")
                .isEqualTo(14);
    }

    @Test
    void staleWindow_defersToLatestStatsDate() throws Exception {
        // 聚合任务停摆：stats 只有 T-10/T-9 → 窗口锚定 max(stat_date)=T-9 顺延，不 5xx、不空榜
        insertSpot(9, "顺延景点");
        insertGuideStats(1009, 10, 4);
        insertGuideStats(1009, 9, 6);

        HttpResponse<String> response = get("/api/home/top-spots");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode items = body(response);
        assertThat(items).hasSize(1);
        assertThat(items.get(0).path("views_7d").asLong()).isEqualTo(10);
    }

    // ---------- limit 矩阵与冷启动 ----------

    @Test
    void limitMatrix_outOfRangeReturns422WithStableCode() throws Exception {
        insertSpot(1, "一点");
        insertGuideStats(1001, 1, 1);

        for (String invalid : List.of("0", "21")) {
            HttpResponse<String> response = get("/api/home/top-spots?limit=" + invalid);
            assertThat(response.statusCode())
                    .as("limit=%s → 422", invalid)
                    .isEqualTo(422);
            JsonNode error = body(response);
            assertThat(error.path("error").asText()).isEqualTo("INVALID_LIMIT");
            assertThat(error.path("detail").asText()).isNotBlank();
        }
        for (int valid : List.of(1, 10, 20)) {
            HttpResponse<String> response = get("/api/home/top-spots?limit=" + valid);
            assertThat(response.statusCode()).as("limit=%s → 200", valid).isEqualTo(200);
            assertThat(body(response).size()).isLessThanOrEqualTo(valid);
        }
    }

    @Test
    void coldStart_emptyTables_returns200EmptyArray() throws Exception {
        HttpResponse<String> topSpots = get("/api/home/top-spots");
        HttpResponse<String> hotPosts = get("/api/home/hot-posts");

        assertThat(topSpots.statusCode()).isEqualTo(200);
        assertThat(topSpots.body()).isEqualTo("[]");
        assertThat(hotPosts.statusCode()).isEqualTo(200);
        assertThat(hotPosts.body()).isEqualTo("[]");
    }

    // ---------- 缓存头 ----------

    @Test
    void secondRequest_isCacheHit() throws Exception {
        insertSpot(1, "缓存景点");
        insertGuideStats(1001, 1, 9);

        HttpResponse<String> first = get("/api/home/top-spots?limit=10");
        HttpResponse<String> second = get("/api/home/top-spots?limit=10");

        assertThat(first.headers().firstValue("X-Cache").orElse(""))
                .as("首次经 DB 查询 → MISS").isEqualTo("MISS");
        assertThat(second.headers().firstValue("X-Cache").orElse(""))
                .as("二次同 key 命中 300s TTL 缓存 → HIT").isEqualTo("HIT");
        assertThat(second.body()).isEqualTo(first.body());
    }

    // ---------- editorial 钉位（读侧端到端；算法分支的完备锁在 1.1） ----------

    @Test
    void editorialPin_overridesNaturalOrderDedupAndStaysContinuous() throws Exception {
        insertSpot(1, "甲");
        insertGuideStats(1001, 1, 300);
        insertSpot(2, "乙");
        insertGuideStats(1002, 1, 200);
        insertSpot(3, "丙"); // 自然榜第三，被钉到第 2 位
        insertGuideStats(1003, 1, 100);
        insertSlot(501, "home_top_spots", "spot", 3, 2, 24, 24);

        JsonNode items = body(get("/api/home/top-spots?limit=10"));

        assertThat(ranksOf(items)).containsExactly(1, 2, 3);
        assertThat(items.get(1).path("spot_id").asText()).isEqualTo("3");
        assertThat(items.get(1).path("source").asText()).isEqualTo("editorial");
        assertThat(items.get(1).path("views_7d").asLong()).isEqualTo(100);
        assertThat(items.get(0).path("source").asText()).isEqualTo("auto");
        assertThat(items.get(2).path("spot_id").asText()).isEqualTo("2");
        // 无重复实体
        List<String> ids = new ArrayList<>();
        items.forEach(i -> ids.add(i.path("spot_id").asText()));
        assertThat(ids).doesNotHaveDuplicates();
    }

    @Test
    void disabledOrExpiredSlots_doNotApply() throws Exception {
        insertSpot(1, "甲");
        insertGuideStats(1001, 1, 300);
        insertSpot(2, "乙");
        insertGuideStats(1002, 1, 100);
        // enabled=0
        jdbc.update("INSERT INTO recommend_slots (id, page, slot_key, item_type, item_id, position, start_at, end_at, enabled)"
                        + " VALUES (601, 'home', 'home_top_spots', 'spot', 2, 1, ?, ?, 0)",
                TimestampNow.hoursAgo(24), TimestampNow.hoursAgo(-24));
        // 时间窗已过（start_at<=now<end_at 不成立）；enabled 走列默认 TRUE，验证时间维独立生效
        jdbc.update("INSERT INTO recommend_slots (id, page, slot_key, item_type, item_id, position, start_at, end_at)"
                        + " VALUES (602, 'home', 'home_top_spots', 'spot', 2, 1, ?, ?)",
                TimestampNow.hoursAgo(72), TimestampNow.hoursAgo(48));

        JsonNode items = body(get("/api/home/top-spots"));

        assertThat(items).hasSize(2);
        assertThat(items.get(0).path("spot_id").asText()).isEqualTo("1");
        assertThat(items.get(0).path("source").asText()).isEqualTo("auto");
    }

    // ---------- hot-posts 镜像 HotPost 契约（D-7 占位列的回退语义也在此锁） ----------

    @Test
    void hotPosts_returnsHotPostMirrorFields() throws Exception {
        insertPost(11, "问答帖", 7);
        insertPost(12, "讨论帖", 3);

        JsonNode items = body(get("/api/home/hot-posts"));

        assertThat(items).hasSize(2);
        assertThat(ranksOf(items)).containsExactly(1, 2);
        JsonNode first = items.get(0);
        assertThat(first.path("post_id").asText()).isEqualTo("11");
        assertThat(first.path("post_id").isTextual()).isTrue();
        assertThat(first.path("title").asText()).isEqualTo("问答帖");
        assertThat(first.path("reply_count").asLong()).isEqualTo(7);
        assertThat(first.path("source").asText()).isEqualTo("auto");
        // 占位 posts 表无 author/post_type/tags/last_reply 列（D-7）：回退语义
        assertThat(first.has("author")).as("author 字段必存在（可 {nickname:null}）").isTrue();
        assertThat(first.path("author").has("nickname")).isTrue();
        assertThat(first.path("post_type").asText()).isEqualTo("discussion");
        assertThat(first.path("tags").isArray()).isTrue();
        assertThat(first.path("last_reply_at").asText()).contains("T"); // ISO8601 UTC
    }

    @Test
    void hotPosts_limitInvalid_still422() throws Exception {
        insertPost(11, "帖", 1);
        HttpResponse<String> response = get("/api/home/hot-posts?limit=0");
        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(body(response).path("error").asText()).isEqualTo("INVALID_LIMIT");
    }
}
