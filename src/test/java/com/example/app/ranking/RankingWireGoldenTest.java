package com.example.app.ranking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * change: add-typed-controller-responses §1.1/§1.2 —— 改造<b>前</b>的 wire 逐字节快照（characterization 锁）。
 *
 * <p><b>为什么必须有这个类</b>：本变更把 6 个 {@code ResponseEntity<String>} 与手工
 * {@code LinkedHashMap} 组装换成具名视图，判据是「wire 逐字节不变」。但改造前全仓对 ranking
 * 响应体<b>没有任何整体字面量锁</b>——够得上整串比较的只有 {@link HomeRankingHttpTest} 的
 * {@code :220}/{@code :222}（空榜 {@code "[]"}）与 {@code :239}（HIT 体等于 MISS 体），其余全是
 * 零散的逐字段取值断言。缺口因此是具体可列的：① <b>键序零覆盖</b>（实测——把 {@code rank} 与
 * {@code source} 两个 {@code put} 调换，既有 37 例全绿，连 {@code OpenApiContractTest} 也无感）；
 * ② 响应 {@code Content-Type} 零覆盖；③ {@code author.nickname} 的 null 零覆盖；
 * ④ {@code last_reply_at} 只断 {@code contains("T")}，{@code 10:00Z} 与 {@code 10:00:00Z} 分不清；
 * ⑤ {@code tags} 只断 {@code isArray()}，塞进真标签也不红。反之字段改名<b>是</b>会被
 * {@code :139}/{@code :143} 那类取值断言拦住的——本类补的是上面这五项，不替代它们。
 *
 * <p><b>确定性从哪来</b>：自然榜候选经 {@code @MockitoBean RankingQueryRepository} 直接给行
 * （见 {@code Home} 的 {@code prime()}），所以本类不含日期算术、与 {@code views_7d} 的窗口口径解耦；
 * {@code last_reply_at} 由 {@code PostRow.publishedAt} 的 {@code Instant.toString()} 得出，
 * 两个固定时刻刻意取"一个带秒、一个整分零秒"。实测（JDK 27）{@code Instant.toString()} 对整分时刻
 * 仍写出 {@code :00} 秒、只省略零纳秒——这与"ISO 时刻可省略零秒"的直觉相反，恰是最容易被换成
 * 自定义 pattern 而悄悄改掉的一点，故两例都锁。
 *
 * <p><b>刻意包含的脏输入</b>：中文标题（锁"非 ASCII 按 UTF-8 原样写出、不做 \\uXXXX 转义"）、含空格与 {@code ?&=} 的
 * URL、以及含双引号与反斜杠的 URL（锁 JSON 字符串转义）——这三件事在改造后由 Jackson 注解路径
 * 承担，最容易悄悄变化。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RankingWireGoldenTest {

    static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RankingCache rankingCache;

    final HttpClient client = HttpClient.newHttpClient();

    /** 与 {@code HomeRankingHttpTest#clearAndPrime} 同一动作序：先失效缓存，再清六表。 */
    void clearAll() {
        rankingCache.invalidateAll();
        for (String table : List.of("recommend_slots", "page_view_stats", "page_view_events", "guide", "spot", "posts")) {
            jdbc.update("DELETE FROM " + table);
        }
    }

    HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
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

    /** spot 及其默认 guide（id = 1000 + spotId）；两表 published_at 不进 wire，取 now 即可。 */
    void insertSpot(long id, String title, String coverUrl) {
        jdbc.update("INSERT INTO spot (id, title, cover_url, published_at) VALUES (?, ?, ?, ?)",
                id, title, coverUrl, HomeRankingHttpTest.TimestampNow.now());
        jdbc.update("INSERT INTO guide (id, spot_id, published_at) VALUES (?, ?, ?)",
                1000 + id, id, HomeRankingHttpTest.TimestampNow.now());
    }

    /** 生效推荐位：start_at = now-hoursAgoStart，end_at = now+hoursAheadEnd（findEffective 为右开）。 */
    void insertEffectiveSlot(long id, String slotKey, String itemType, long itemId, int position) {
        jdbc.update("INSERT INTO recommend_slots (id, page, slot_key, item_type, item_id, position, start_at, end_at, enabled)"
                        + " VALUES (?, 'home', ?, ?, ?, ?, ?, ?, 1)",
                id, slotKey, itemType, itemId, position,
                HomeRankingHttpTest.TimestampNow.hoursAgo(1), HomeRankingHttpTest.TimestampNow.hoursAgo(-1));
    }

    /** 对象的键序（保序，逐字节锁的等价可读形态；LinkedHashMap 读出即插入序）。 */
    static List<String> keysOf(JsonNode object) {
        return new ArrayList<>(object.propertyNames());
    }

    /**
     * 公开读接口两榜的逐字节快照。自然榜候选按 §1.1 规定的 {@code @MockitoBean RankingQueryRepository}
     * 夹具直接给行（同 {@code CacheAndAlertTest.CacheHitNoDbTest} 的形态），因此本类与
     * {@code views_7d} 的窗口/锚点口径<b>解耦</b>：那是 {@code HomeRankingHttpTest} 的职责，
     * 本类只锁"给定候选 → 出参字节"这一段。好处是聚合口径将来合法变更时不会误伤 wire 快照，
     * 坏处是它看不见 SQL——两条锁缺一不可，不可用本类替代那条。
     *
     * <p>推荐位仍走真实 H2（{@link #insertEffectiveSlot}），因为 {@code RankingOverlay} 的
     * 钉位/顺延要用真仓储；由此锁住 editorial 覆写自然榜第 2 名后的完整体。
     */
    @Nested
    class Home {

        /** 中文 + 空格 + {@code ?&=}：锁"非 ASCII 与保留字符按原样写出"。 */
        static final String COVER_SPACED = "https://cdn.example.com/a b?x=1&y=2";
        /** 双引号 + 反斜杠：锁 JSON 字符串转义（唯一需转义的 cover）。 */
        static final String COVER_QUOTED = "https://cdn.example.com/q\"z\\.jpg";
        /** 上一行在 JSON 文本里的形态——期望串必须写转义后的字节，而非 Java 侧的字面值。 */
        static final String COVER_QUOTED_JSON = "https://cdn.example.com/q\\\"z\\\\.jpg";

        /** 带秒的时刻。 */
        static final Instant PUBLISHED_WITH_SECONDS = Instant.parse("2026-01-15T08:30:45Z");
        /** 整分零秒零纳秒的时刻：实测（JDK 27）仍写出 {@code :00}、只省略纳秒段。 */
        static final Instant PUBLISHED_ON_THE_MINUTE = Instant.parse("2026-02-20T10:00:00Z");

        static final String TOP_SPOTS_GOLDEN = "["
                + "{\"spot_id\":\"11\",\"title\":\"西湖音乐喷泉\",\"cover_url\":\"" + COVER_SPACED
                + "\",\"views_7d\":470,\"rank\":1,\"source\":\"auto\"},"
                + "{\"spot_id\":\"33\",\"title\":\"雷峰塔\",\"cover_url\":\"" + COVER_QUOTED_JSON
                + "\",\"views_7d\":0,\"rank\":2,\"source\":\"editorial\"},"
                + "{\"spot_id\":\"22\",\"title\":\"灵隐寺\",\"cover_url\":\"https://cdn.example.com/spot-22.jpg"
                + "\",\"views_7d\":200,\"rank\":3,\"source\":\"auto\"}"
                + "]";

        static final String HOT_POSTS_GOLDEN = "["
                + "{\"post_id\":\"101\",\"title\":\"求推荐：杭州一日游\",\"reply_count\":30,\"rank\":1,"
                + "\"source\":\"auto\",\"author\":{\"nickname\":null},\"post_type\":\"discussion\",\"tags\":[],"
                + "\"last_reply_at\":\"2026-01-15T08:30:45Z\"},"
                + "{\"post_id\":\"102\",\"title\":\"test \\\"quoted\\\" post\",\"reply_count\":12,\"rank\":2,"
                + "\"source\":\"auto\",\"author\":{\"nickname\":null},\"post_type\":\"discussion\",\"tags\":[],"
                + "\"last_reply_at\":\"2026-02-20T10:00:00Z\"}"
                + "]";

        @MockitoBean
        RankingQueryRepository candidates;

        @BeforeEach
        void prime() {
            clearAll();
            // 榜序由夹具给的列表序决定（SQL 的 ORDER BY 已被 mock 替掉），锁的是服务层与序列化层。
            when(candidates.spotCandidates(any(LocalDate.class))).thenReturn(List.of(
                    new RankingQueryRepository.SpotRow(11, "西湖音乐喷泉", COVER_SPACED, 470),
                    new RankingQueryRepository.SpotRow(22, "灵隐寺", "https://cdn.example.com/spot-22.jpg", 200),
                    new RankingQueryRepository.SpotRow(33, "雷峰塔", COVER_QUOTED, 0)));
            when(candidates.postCandidates()).thenReturn(List.of(
                    new RankingQueryRepository.PostRow(101, "求推荐：杭州一日游", 30, PUBLISHED_WITH_SECONDS),
                    new RankingQueryRepository.PostRow(102, "test \"quoted\" post", 12, PUBLISHED_ON_THE_MINUTE)));
            insertEffectiveSlot(7, "home_top_spots", "spot", 33, 2);
        }

        @Test
        void topSpotsBodyIsByteLocked() throws Exception {
            HttpResponse<String> miss = get("/api/home/top-spots");

            assertThat(miss.statusCode()).isEqualTo(200);
            assertThat(miss.headers().firstValue("Content-Type")).hasValue("application/json");
            assertThat(miss.headers().firstValue("X-Cache")).hasValue("MISS");
            assertThat(miss.body()).isEqualTo(TOP_SPOTS_GOLDEN);

            JsonNode first = MAPPER.readTree(miss.body()).get(0);
            assertThat(keysOf(first)).containsExactly("spot_id", "title", "cover_url", "views_7d", "rank", "source");
            assertThat(first.path("spot_id").isTextual()).isTrue();
            assertThat(first.path("views_7d").isNumber()).isTrue();
            assertThat(first.path("cover_url").asString()).isEqualTo(COVER_SPACED);
            assertThat(MAPPER.readTree(miss.body()).get(1).path("cover_url").asString()).isEqualTo(COVER_QUOTED);
        }

        @Test
        void topSpotsCacheHitReplaysSameBytes() throws Exception {
            String miss = get("/api/home/top-spots").body();

            HttpResponse<String> hit = get("/api/home/top-spots");

            assertThat(hit.headers().firstValue("X-Cache")).hasValue("HIT");
            assertThat(hit.body()).isEqualTo(miss).isEqualTo(TOP_SPOTS_GOLDEN);
        }

        @Test
        void hotPostsBodyIsByteLocked() throws Exception {
            HttpResponse<String> miss = get("/api/home/hot-posts");

            assertThat(miss.statusCode()).isEqualTo(200);
            assertThat(miss.headers().firstValue("Content-Type")).hasValue("application/json");
            assertThat(miss.headers().firstValue("X-Cache")).hasValue("MISS");
            assertThat(miss.body()).isEqualTo(HOT_POSTS_GOLDEN);

            JsonNode first = MAPPER.readTree(miss.body()).get(0);
            assertThat(keysOf(first)).containsExactly("post_id", "title", "reply_count", "rank", "source",
                    "author", "post_type", "tags", "last_reply_at");
            assertThat(keysOf(first.path("author"))).containsExactly("nickname");
            assertThat(first.path("post_id").isTextual()).isTrue();
            assertThat(first.path("author").path("nickname").isNull()).isTrue();
            assertThat(first.path("tags").isArray()).isTrue();
            assertThat(first.path("tags").isEmpty()).isTrue();
        }

        /**
         * D-7 占位回退常量的字面锁：{@code author.nickname} 恒 null、{@code post_type} 恒 discussion、
         * {@code tags} 恒空数组。这三项在改造后由 DTO 字段初始化承担，是最容易被"顺手补真值"改动的地方。
         */
        @Test
        void hotPostsFallbackConstantsAreLocked() throws Exception {
            JsonNode array = MAPPER.readTree(get("/api/home/hot-posts").body());

            assertThat(array).hasSize(2);
            for (JsonNode item : array) {
                assertThat(keysOf(item.path("author"))).containsExactly("nickname");
                assertThat(item.path("author").path("nickname").isNull()).isTrue();
                assertThat(item.path("post_type").asString()).isEqualTo("discussion");
                assertThat(item.path("tags").toString()).isEqualTo("[]");
            }
        }

        /**
         * last_reply_at 的时刻文本形态：零秒必须写出（{@code 10:00:00Z} 而非 {@code 10:00Z}）、
         * 零纳秒必须省略（无 {@code .000}）。改造后若换成带固定 pattern 的 DateTimeFormatter
         * 或改用其他 temporal 类型，这两条至少断掉一条。
         */
        @Test
        void lastReplyAtUsesInstantToStringForm() throws Exception {
            JsonNode array = MAPPER.readTree(get("/api/home/hot-posts").body());

            assertThat(array.get(0).path("last_reply_at").asString()).isEqualTo("2026-01-15T08:30:45Z");
            assertThat(array.get(1).path("last_reply_at").asString()).isEqualTo("2026-02-20T10:00:00Z");
            assertThat(array.get(1).path("last_reply_at").asString()).doesNotContain(".");
        }

        @Test
        void hotPostsCacheHitReplaysSameBytes() throws Exception {
            String miss = get("/api/home/hot-posts").body();

            HttpResponse<String> hit = get("/api/home/hot-posts");

            assertThat(hit.headers().firstValue("X-Cache")).hasValue("HIT");
            assertThat(hit.body()).isEqualTo(miss).isEqualTo(HOT_POSTS_GOLDEN);
        }

        /** 两榜是独立缓存键：一榜 HIT 不得影响另一榜。 */
        @Test
        void twoBoardsUseSeparateCacheKeys() throws Exception {
            get("/api/home/top-spots");

            assertThat(get("/api/home/top-spots").headers().firstValue("X-Cache")).hasValue("HIT");
            assertThat(get("/api/home/hot-posts").headers().firstValue("X-Cache")).hasValue("MISS");
        }

        /** limit 参与缓存键，且 limit 截断发生在覆盖之后（limit=2 仍在第 2 名覆写 editorial）。 */
        @Test
        void limitIsPartOfCacheKey() throws Exception {
            assertThat(get("/api/home/top-spots?limit=2").body())
                    .doesNotContain("\"spot_id\":\"22\"")
                    .startsWith("[{\"spot_id\":\"11\"");
            assertThat(get("/api/home/top-spots?limit=2").headers().firstValue("X-Cache")).hasValue("HIT");
            assertThat(get("/api/home/top-spots?limit=3").headers().firstValue("X-Cache")).hasValue("MISS");
            assertThat(get("/api/home/top-spots?limit=3").body()).isEqualTo(TOP_SPOTS_GOLDEN);
        }

    }

    /**
     * 管理 API 四个写/读端点的逐字节快照。{@code id} 是自增值、{@code updated_at} 是库内时间戳，
     * 二者无法写死，故用 {@link #byteLock} 把它们记为唯一两处通配、其余逐字符相等——
     * 这样键序、键名、半数字段的引号形态仍然全部进锁。
     *
     * <p>{@code start_at} 经 {@code Instant.parse} → DATETIME(3) → {@code Timestamp#toInstant}
     * → {@code Instant#toString} 四环往返，实测（JDK 27）响应文本与请求文本逐字符相同
     * （{@code 2026-01-01T00:00:00Z} 进、{@code 2026-01-01T00:00:00Z} 出）。这条"往返恒等"性质
     * 在改造后由 DTO 的 String 字段承担——若换成 Instant 字段加默认序列化器，毫秒精度会浮现，这里判红。
     */
    @Nested
    @SpringBootTest(
            webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
            properties = "homepage.admin.api-token=test-token")
    class Admin {

        static final String TOKEN = "test-token";
        /** DATETIME(3) 往返后的时刻文本：秒恒写出、毫秒为零时省略（updated_at 取值本身不可预知，只锁形态）。 */
        static final String TIMESTAMP_REGEX = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,3})?Z";

        static final String CREATE_BODY = "{\"page\":\"home\",\"slot_key\":\"home_top_spots\",\"item_type\":\"spot\","
                + "\"item_id\":11,\"position\":2,\"start_at\":\"2026-01-01T00:00:00Z\","
                + "\"end_at\":\"2027-01-01T00:00:00Z\",\"enabled\":true}";

        /**
         * 期望串照常按字面写全，只把无法预知的两处写成占位：{@code #ID#}（自增主键）与
         * {@code #TS#}（库内时间戳）。其余每个字符都进 regex 逐字符比较——键序、键名、紧凑度全锁住。
         */
        static String byteLock(String expected) {
            StringBuilder regex = new StringBuilder();
            java.util.regex.Matcher marks = Pattern.compile("#ID#|#TS#").matcher(expected);
            int consumed = 0;
            while (marks.find()) {
                regex.append(Pattern.quote(expected.substring(consumed, marks.start())));
                regex.append("#ID#".equals(marks.group()) ? "\\d+" : TIMESTAMP_REGEX);
                consumed = marks.end();
            }
            return regex.append(Pattern.quote(expected.substring(consumed))).toString();
        }

        @BeforeEach
        void primeSpot() {
            clearAll();
            insertSpot(11, "西湖音乐喷泉", "https://cdn.example.com/spot-11.jpg");
        }

        @Test
        void createBodyIsByteLocked() throws Exception {
            HttpResponse<String> created = send("POST", "/api/admin/recommend-slots", CREATE_BODY, TOKEN);

            assertThat(created.statusCode()).isEqualTo(201);
            assertThat(created.headers().firstValue("Content-Type")).hasValue("application/json");
            assertThat(created.body()).matches(byteLock(
                    "{\"id\":#ID#,\"page\":\"home\",\"slot_key\":\"home_top_spots\",\"item_type\":\"spot\","
                            + "\"item_id\":11,\"position\":2,\"start_at\":\"2026-01-01T00:00:00Z\","
                            + "\"end_at\":\"2027-01-01T00:00:00Z\",\"enabled\":true,\"updated_at\":\"#TS#\"}"));
            assertThat(keysOf(MAPPER.readTree(created.body()))).containsExactly("id", "page", "slot_key",
                    "item_type", "item_id", "position", "start_at", "end_at", "enabled", "updated_at");
        }

        /** 列表体是 {@code mapper.writeValueAsString(List<Map>)}：紧凑数组、无空格、按 id 升序、元素字节同 POST。 */
        @Test
        void listBodyIsByteLockedAndOrderedById() throws Exception {
            String first = send("POST", "/api/admin/recommend-slots", CREATE_BODY, TOKEN).body();
            String second = send("POST", "/api/admin/recommend-slots",
                    CREATE_BODY.replace("\"position\":2", "\"position\":5"), TOKEN).body();

            HttpResponse<String> list = send("GET", "/api/admin/recommend-slots", null, TOKEN);

            assertThat(list.statusCode()).isEqualTo(200);
            assertThat(list.body()).isEqualTo("[" + first + "," + second + "]");
        }

        @Test
        void replaceBodyIsByteLocked() throws Exception {
            long id = MAPPER.readTree(send("POST", "/api/admin/recommend-slots", CREATE_BODY, TOKEN).body())
                    .path("id").asLong();

            HttpResponse<String> replaced = send("PUT", "/api/admin/recommend-slots/" + id,
                    CREATE_BODY.replace("\"position\":2", "\"position\":5")
                            .replace("2026-01-01T00:00:00Z", "2026-03-01T12:00:30Z"),
                    TOKEN);

            assertThat(replaced.statusCode()).isEqualTo(200);
            assertThat(replaced.body()).matches(byteLock(
                    "{\"id\":" + id + ",\"page\":\"home\",\"slot_key\":\"home_top_spots\",\"item_type\":\"spot\","
                            + "\"item_id\":11,\"position\":5,\"start_at\":\"2026-03-01T12:00:30Z\","
                            + "\"end_at\":\"2027-01-01T00:00:00Z\",\"enabled\":true,\"updated_at\":\"#TS#\"}"));
        }

        /** PATCH 只给 enabled：其余字段必须原样保留（合并语义的字节锁），enabled 翻成 false。 */
        @Test
        void patchBodyIsByteLockedAndMergesUnsuppliedFields() throws Exception {
            long id = MAPPER.readTree(send("POST", "/api/admin/recommend-slots", CREATE_BODY, TOKEN).body())
                    .path("id").asLong();

            HttpResponse<String> patched = send("PATCH", "/api/admin/recommend-slots/" + id,
                    "{\"enabled\":false}", TOKEN);

            assertThat(patched.statusCode()).isEqualTo(200);
            assertThat(patched.body()).matches(byteLock(
                    "{\"id\":" + id + ",\"page\":\"home\",\"slot_key\":\"home_top_spots\",\"item_type\":\"spot\","
                            + "\"item_id\":11,\"position\":2,\"start_at\":\"2026-01-01T00:00:00Z\","
                            + "\"end_at\":\"2027-01-01T00:00:00Z\",\"enabled\":false,\"updated_at\":\"#TS#\"}"));
        }

        /** 空列表必须是 {@code []} 而非 {@code null}：改成 DTO 集合后最容易悄悄变成 {@code null} 的一处。 */
        @Test
        void emptyListBodyIsBareBracket() throws Exception {
            HttpResponse<String> list = send("GET", "/api/admin/recommend-slots", null, TOKEN);

            assertThat(list.statusCode()).isEqualTo(200);
            assertThat(list.body()).isEqualTo("[]");
        }
    }
}
