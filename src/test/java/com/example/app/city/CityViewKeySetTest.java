package com.example.app.city;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * city 对外形状的线上级<b>键集与键序</b>锁（change: add-city-module，tasks 1.4）。
 *
 * <p><b>期望清单的出处是需求，不是实现</b>：下面的六键与十九键逐字重抄自
 * {@code openspec/changes/add-city-module/specs/cities/spec.md} 的两条 Requirement
 * （「CitySummary 视图为六键且键序固定」「城市详情端点返回十九键全量视图」），
 * MUST NOT 由 {@code CityViews} 的任何常量或反射拼出。让被测类型自己声明"我该有哪些键"是自我论证：
 * 实现删一个键、期望跟着删一个键，锁当场归零。手法与 {@code PostViewKeySetTest} 同源
 * （{@code propertyNames()} 保留线上文档序）。
 *
 * <p><b>与 {@code CityApiHttpTest} 的分工</b>：那个类锁行为（排序、筛选、量控、404 同形、
 * JSON 列的解析结果），只在个别用例上顺手看一两个键；本类把有序恰等铺到<b>全部四个</b>出参形状
 * （列表外壳 / 列表元素 / 详情 / 错误体）上，并且用同一份形状的两种数据（写满的行与最小行）
 * 各打一遍——"可空键以 null 在位"这条只有后者能证。往视图里加一个键、或给错误体补
 * {@code timestamp}，只有本类会当场红。
 *
 * <p>{@code @SpringBootTest} 起真进程而不是用反射读 record 组件序：组件声明序对了但
 * {@code @JsonNaming} 从错的半包（{@code com.fasterxml.*}）导入时，编译通过、键名静默回到
 * camelCase（{@code AuthDtos} 类注在册的坑）。反射读不到这件事，线上级判据读得到。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CityViewKeySetTest {

    /** spec「CitySummary 视图为六键」那一行的六个键，顺序即线上序。 */
    private static final List<String> SIX_KEYS = List.of("slug", "name", "name_en", "category",
            "summary", "cover_url");

    /** spec「详情端点返回十九键」那一行的十九个键，顺序即线上序（基础→地理→文化→媒体→实用→时刻）。 */
    private static final List<String> NINETEEN_KEYS = List.of("slug", "name", "name_en", "category",
            "summary", "province", "latitude", "longitude", "timezone", "description", "highlights",
            "cover_url", "gallery", "video_url", "best_season", "transport_note", "tips",
            "created_at", "updated_at");

    /** 列表外壳：spec 写的是 {@code {items:[CitySummary]}}，一键。 */
    private static final List<String> SHELL_KEYS = List.of("items");

    /** 错误体：spec「恰两键、固定序 error → detail」。 */
    private static final List<String> TWO_KEYS = List.of("error", "detail");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CityRepository repository;

    final HttpClient client = HttpClient.newHttpClient();

    private final List<Long> inserted = new ArrayList<>();

    @BeforeEach
    void emptyCatalog() {
        repository.deleteAll();
    }

    @AfterEach
    void removeOwnRows() {
        CityRows.removeAll(jdbc, inserted);
        inserted.clear();
    }

    private long full(String slug, String category) {
        long id = CityRows.insertFull(jdbc, slug, category);
        inserted.add(id);
        return id;
    }

    private long minimal(String slug, String category) {
        long id = CityRows.insertMinimal(jdbc, slug, category);
        inserted.add(id);
        return id;
    }

    // --------------------------------------------------------------- 三个正常形状

    @Test
    void listShellIsExactlyOneKey() throws Exception {
        full("hangzhou", "historic");

        assertThat(keysOf(json(send("/api/cities")))).as("列表外壳一键")
                .containsExactlyElementsOf(SHELL_KEYS);
    }

    @Test
    void listItemIsExactlySixOrderedKeys_whenRowIsFullyPopulated() throws Exception {
        full("hangzhou", "historic");

        assertKeys(keysOf(json(send("/api/cities")).path("items").get(0)), SIX_KEYS, "写满行的列表元素");
    }

    /**
     * 最小行（只有三列有值、其余 NULL 或 DDL 默认）走同一条键序断言。
     *
     * <p>这一条的存在理由：视图一旦挂上 {@code @JsonInclude(NON_NULL)}，写满行的用例照样全绿——
     * 它每个键都有值。可空键在真实数据里缺席才是常态，"可为 null"与"可省略"对客户端是两个契约，
     * 前者才允许无条件读六个键。
     */
    @Test
    void listItemIsExactlySixOrderedKeys_whenNullableColumnsAreNull() throws Exception {
        minimal("zhaotong", "frontier");

        JsonNode item = json(send("/api/cities")).path("items").get(0);

        assertKeys(keysOf(item), SIX_KEYS, "最小行的列表元素");
        assertThat(item.path("summary").isNull()).isTrue();
        assertThat(item.path("cover_url").isNull()).isTrue();
    }

    @Test
    void detailIsExactlyNineteenOrderedKeys_whenRowIsFullyPopulated() throws Exception {
        full("hangzhou", "historic");

        assertKeys(keysOf(json(send("/api/cities/hangzhou"))), NINETEEN_KEYS, "写满行的详情");
    }

    @Test
    void detailIsExactlyNineteenOrderedKeys_whenNullableColumnsAreNull() throws Exception {
        minimal("zhaotong", "frontier");

        assertKeys(keysOf(json(send("/api/cities/zhaotong"))), NINETEEN_KEYS, "最小行的详情");
    }

    // --------------------------------------------------------------- 错误体

    @Test
    void bothFourTWOTypesShareTheSameTwoOrderedKeys() throws Exception {
        for (String path : List.of("/api/cities?limit=0", "/api/cities?category=bogus")) {
            HttpResponse<String> response = send(path);

            assertThat(response.statusCode()).as("GET %s", path).isEqualTo(422);
            assertKeys(keysOf(MAPPER.readTree(response.body())), TWO_KEYS, "422 错误体");
        }
    }

    @Test
    void fourOFourIsTheSameTwoOrderedKeys() throws Exception {
        HttpResponse<String> response = send("/api/cities/nope");

        assertThat(response.statusCode()).isEqualTo(404);
        assertKeys(keysOf(MAPPER.readTree(response.body())), TWO_KEYS, "404 错误体");
    }

    /**
     * 键序的<b>稳定性</b>而不是只有正确性：同一请求连打两次，字节必须相同。
     *
     * <p>{@code RankingError} 类注记着这条判据为什么要在册——那两个字段的错误体在换成 record
     * 之前用 {@code Map.of} 构造，迭代序带每次 JVM 启动重取的随机盐，实测同一份代码两次构建
     * 跑出相反键序。一次请求看不出随机性，所以"有序恰等"必须配一条"重复请求逐字节一致"。
     */
    @Test
    void errorBodyIsByteIdenticalAcrossRepeatedRequests() throws Exception {
        String first = send("/api/cities?limit=0").body();
        String second = send("/api/cities?limit=0").body();

        assertThat(second).isEqualTo(first);
    }

    // --------------------------------------------------------------- 夹具

    private void assertKeys(List<String> actual, List<String> expected, String where) {
        assertThat(actual).as("%s 的键集与键序", where).containsExactlyElementsOf(expected);
    }

    JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode())
                .as("夹具请求本身要成功；实际体：%s", response.body())
                .isBetween(200, 299);
        return MAPPER.readTree(response.body());
    }

    HttpResponse<String> send(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** Jackson 3 的取键方法是 {@code propertyNames()}，返回序即线上文档序。 */
    static List<String> keysOf(JsonNode node) {
        return new ArrayList<>(node.propertyNames());
    }
}
