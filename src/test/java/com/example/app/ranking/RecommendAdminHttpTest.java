package com.example.app.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * change: add-homepage-data-aggregation —— tasks 1.4，管理 API HTTP 集成（D-6 fail-closed / 手写校验）。
 * 两个顶层类共享一个文件：主类挂 `homepage.admin.api-token=test-token` 走鉴权放行路径；
 * FailClosed 类不挂属性模拟「env 未配置 token」→ 一律 401。
 * 属性名用 Spring 宽松绑定的 `homepage.admin.api-token`，生产侧 env 即 ADMIN_API_TOKEN。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "homepage.admin.api-token=test-token")
class RecommendAdminHttpTest {

    static final ObjectMapper MAPPER = new ObjectMapper();
    static final String TOKEN = "test-token";

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void clear() {
        for (String table : List.of("recommend_slots", "page_view_stats", "page_view_events", "guide", "spot", "posts")) {
            jdbc.update("DELETE FROM " + table);
        }
    }

    HttpResponse<String> send(String method, String path, String json, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) {
            builder.header("X-Admin-Token", token);
        }
        builder.method(method, json == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) {
            builder.header("Content-Type", "application/json");
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    JsonNode body(HttpResponse<String> response) {
        try {
            return MAPPER.readTree(response.body());
        } catch (Exception e) {
            throw new AssertionError("响应体不是合法 JSON: " + response.body(), e);
        }
    }

    static String validBody(long itemId, int position) {
        return """
                {"page":"home","slot_key":"home_top_spots","item_type":"spot","item_id":%d,\
                "position":%d,"start_at":"2026-01-01T00:00:00Z","end_at":"2027-01-01T00:00:00Z","enabled":true}
                """.formatted(itemId, position).replace("\\\n", "");
    }

    long slotRowCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM recommend_slots", Long.class);
    }

    @Test
    void crudLifecycle_returns201WithIdAndTimestamps_thenPatchPutDelete() throws Exception {
        jdbc.update("INSERT INTO spot (id, title, cover_url, published_at) VALUES (555, '推荐位景点', 'https://cdn/x.jpg', ?)",
                java.sql.Timestamp.from(Instant.now()));

        HttpResponse<String> created = send("POST", "/api/admin/recommend-slots", validBody(555, 3), TOKEN);
        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode view = body(created);
        long id = view.path("id").asLong();
        assertThat(id).isPositive();
        assertThat(view.path("updated_at").asText()).contains("T");
        assertThat(view.path("page").asText()).isEqualTo("home");
        assertThat(view.path("enabled").asBoolean()).isTrue();

        // GET 列表（page 过滤）
        HttpResponse<String> list = send("GET", "/api/admin/recommend-slots?page=home", null, TOKEN);
        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(body(list)).hasSize(1);

        // PATCH 局部：enabled=false
        HttpResponse<String> patched = send("PATCH", "/api/admin/recommend-slots/" + id, "{\"enabled\":false}", TOKEN);
        assertThat(patched.statusCode()).isEqualTo(200);
        assertThat(body(patched).path("enabled").asBoolean()).isFalse();

        // PUT 全量：position 改 5
        HttpResponse<String> put = send("PUT", "/api/admin/recommend-slots/" + id, validBody(555, 5), TOKEN);
        assertThat(put.statusCode()).isEqualTo(200);
        assertThat(body(put).path("position").asInt()).isEqualTo(5);

        // DELETE → 204，之后 404
        HttpResponse<String> deleted = send("DELETE", "/api/admin/recommend-slots/" + id, null, TOKEN);
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(slotRowCount()).isZero();
        HttpResponse<String> gone = send("PATCH", "/api/admin/recommend-slots/" + id, "{\"enabled\":false}", TOKEN);
        assertThat(gone.statusCode()).isEqualTo(404);
    }

    @Test
    void negativeMatrix_allReturn422WithSpecificCodes_andNoPartialRows() throws Exception {
        jdbc.update("INSERT INTO spot (id, title, cover_url, published_at) VALUES (555, '存在', 'https://cdn/x.jpg', ?)",
                java.sql.Timestamp.from(Instant.now()));

        record Negative(String name, String json, String code) {}
        List<Negative> negatives = List.of(
                new Negative("position 下界", validBody(555, 0), "INVALID_POSITION"),
                new Negative("position 上界", validBody(555, 21), "INVALID_POSITION"),
                new Negative("时间窗倒置", """
                        {"page":"home","slot_key":"home_top_spots","item_type":"spot","item_id":555,\
                        "position":3,"start_at":"2027-01-01T00:00:00Z","end_at":"2026-01-01T00:00:00Z","enabled":true}
                        """.replace("\\\n", ""), "INVALID_TIME_WINDOW"),
                new Negative("item_id 不存在", validBody(999999, 3), "ITEM_NOT_FOUND"),
                new Negative("slot_key 枚举", """
                        {"page":"home","slot_key":"home_random","item_type":"spot","item_id":555,\
                        "position":3,"start_at":"2026-01-01T00:00:00Z","end_at":"2027-01-01T00:00:00Z","enabled":true}
                        """.replace("\\\n", ""), "INVALID_SLOT_KEY"),
                new Negative("item_type 与实体分型不符（posts 里的 id 按 spot 校验）", """
                        {"page":"home","slot_key":"home_hot_posts","item_type":"post","item_id":555,\
                        "position":3,"start_at":"2026-01-01T00:00:00Z","end_at":"2027-01-01T00:00:00Z","enabled":true}
                        """.replace("\\\n", ""), "ITEM_NOT_FOUND"));

        for (Negative negative : negatives) {
            HttpResponse<String> response = send("POST", "/api/admin/recommend-slots", negative.json(), TOKEN);
            assertThat(response.statusCode())
                    .as("%s → 422", negative.name())
                    .isEqualTo(422);
            assertThat(body(response).path("error").asText())
                    .as("%s 错误码", negative.name())
                    .isEqualTo(negative.code());
            assertThat(body(response).path("detail").asText()).isNotBlank();
            assertThat(slotRowCount())
                    .as("%s 后表内零半成品行（单事务）", negative.name())
                    .isZero();
        }
    }

    @Test
    void wrongToken_is401() throws Exception {
        HttpResponse<String> response = send("GET", "/api/admin/recommend-slots?page=home", null, "wrong-token");
        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    void writeInvalidatesHomeRankingCache_withinFiveSeconds() throws Exception {
        // 先灌自然榜并请求至缓存 HIT
        jdbc.update("INSERT INTO spot (id, title, cover_url, published_at) VALUES (1, '甲', 'https://cdn/1.jpg', ?)",
                java.sql.Timestamp.from(Instant.now()));
        jdbc.update("INSERT INTO guide (id, spot_id, published_at) VALUES (101, 1, ?)",
                java.sql.Timestamp.from(Instant.now()));
        jdbc.update("INSERT INTO page_view_stats (entity_type, entity_id, stat_date, views) VALUES ('guide', 101, ?, 99)",
                java.time.LocalDate.now(HomeRankingHttpTest.AGG_ZONE));
        jdbc.update("INSERT INTO spot (id, title, cover_url, published_at) VALUES (2, '乙', 'https://cdn/2.jpg', ?)",
                java.sql.Timestamp.from(Instant.now()));
        assertThat(client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/home/top-spots"))
                .GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        HttpResponse<String> cached = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/home/top-spots"))
                        .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(cached.headers().firstValue("X-Cache").orElse("")).isEqualTo("HIT");

        // 写管理位（spot 2 钉第 1）→ 5s 内榜单必须 MISS 且钉位生效
        HttpResponse<String> created = send("POST", "/api/admin/recommend-slots", """
                {"page":"home","slot_key":"home_top_spots","item_type":"spot","item_id":2,\
                "position":1,"start_at":"2026-01-01T00:00:00Z","end_at":"2027-01-01T00:00:00Z","enabled":true}
                """.replace("\\\n", ""), TOKEN);
        assertThat(created.statusCode()).isEqualTo(201);

        HttpResponse<String> after = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/home/top-spots"))
                        .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(after.statusCode()).isEqualTo(200);
        assertThat(after.headers().firstValue("X-Cache").orElse("")).isEqualTo("MISS");
        JsonNode first = MAPPER.readTree(after.body()).get(0);
        assertThat(first.path("spot_id").asText()).isEqualTo("2");
        assertThat(first.path("source").asText()).isEqualTo("editorial");
    }

    /** spec 场景「未配置 token 时 fail-closed」：独立上下文模拟 ADMIN_API_TOKEN 缺位。 */
    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
    class FailClosed {

        @LocalServerPort
        int nestedPort;

        HttpResponse<String> get(String path, String token) throws Exception {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + nestedPort + path)).GET();
            if (token != null) {
                builder.header("X-Admin-Token", token);
            }
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }

        @Test
        void noToken_serves401() throws Exception {
            assertThat(get("/api/admin/recommend-slots?page=home", null).statusCode()).isEqualTo(401);
        }

        @Test
        void arbitraryToken_still401_whenEnvUnset() throws Exception {
            assertThat(get("/api/admin/recommend-slots?page=home", "any-token").statusCode()).isEqualTo(401);
            HttpResponse<String> write = client.send(HttpRequest
                    .newBuilder(URI.create("http://127.0.0.1:" + nestedPort + "/api/admin/recommend-slots"))
                    .header("X-Admin-Token", "guess")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(validBody(555, 3)))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(write.statusCode()).isEqualTo(401);
            assertThat(slotRowCount()).as("401 拒绝不得产生数据变更").isZero();
        }

        @Test
        void publicRankingUnaffected_byAuth() throws Exception {
            assertThat(get("/api/home/top-spots", null).statusCode()).isEqualTo(200);
        }
    }
}
