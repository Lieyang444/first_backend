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
 * city 两条公开读端点的线上级实测（change: add-city-module，tasks 1.3）：真起随机端口进程、
 * 用 JDK {@link HttpClient} 打真 HTTP，不用 {@code MockMvc}——后者绕过了安全链与真实序列化，
 * 而"公开可读"和"snake_case 键名"恰好都住在这两样东西上。手法沿用 {@code PostApiHttpTest}。
 *
 * <p>夹具经 {@link CityRows} 直写 SQL（本单元无写侧端口，理由见该类类注），清理走
 * {@link CityRepository#deleteAll()}：{@code cities} 表由本变更新建，此刻只有本域的测试类写它。
 *
 * <p><b>本类锁的三件别处锁不住的东西</b>：① 空目录是 200 而不是 404（第一次访问空站的人
 * 拿到 404 会以为接口没部署）；② 404 的<b>逐字节同形</b>——未知 slug 与含空格 slug 的响应体
 * 必须一字不差，这条判据只在真 HTTP 上成立（percent-decoding 由容器做，MockMvc 的路径变量
 * 不走同一条解码路径）；③ 三个 JSON 列的<b>库内文本 → 线上数组</b>转换，
 * 它是 {@code JdbcCityRepository} 与 {@code CityViews} 的接缝，服务层单测摸不到。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CityApiHttpTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 时间戳形状的宽松判据：{@code DATETIME(3)} 存毫秒，但序列化器是否吐小数位、吐几位
     * 属实现细节（仓内没有第二处 Instant 出参可对照）。这里只锁「ISO-8601 UTC、Z 结尾」，
     * 不把 {@code .000} 这种格式漂移升格成契约。
     */
    private static final String ISO_INSTANT =
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{3,6})?Z$";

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

    private long with(String slug, String category, String column, Object value) {
        long id = CityRows.insertWith(jdbc, slug, category, column, value);
        inserted.add(id);
        return id;
    }

    // --------------------------------------------------------------- 列表

    @Test
    void emptyCatalogIsAnEmptyListNotAnError() throws Exception {
        HttpResponse<String> response = get("/api/cities");

        assertThat(response.statusCode()).as("空目录不是失败").isEqualTo(200);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.propertyNames()).as("外壳恰一键").containsExactly("items");
        // JsonNode 自身是 Iterable<JsonNode>，AssertJ 因此把它当集合：没有 isArray() 这个链式环节，
        // "是不是数组"只能显式读 isArray() 再判布尔，元素个数与空判则走集合断言。
        assertThat(body.path("items").isArray()).as("空目录出数组而不是 null").isTrue();
        assertThat(body.path("items")).as("空目录出空数组").isEmpty();
    }

    @Test
    void itemsAreOrderedBySlugAscending() throws Exception {
        // 插入序刻意是 zhuji/jiaxing/hangzhou 的乱序：升序判据必须来自 SQL 的 ORDER BY，
        // 不能是"插入序恰好看着有序"的假绿。
        full("zhuji", "historic");
        full("jiaxing", "modern");
        full("hangzhou", "historic");

        List<String> slugs = slugsOf(json(get("/api/cities")));

        assertThat(slugs).containsExactly("hangzhou", "jiaxing", "zhuji");
    }

    @Test
    void categoryFilterReturnsOnlyThatCategoryInSlugOrder() throws Exception {
        full("sanya", "coastal");
        full("hangzhou", "historic");
        full("xiamen", "coastal");
        full("beijing", "modern");

        JsonNode body = json(get("/api/cities?category=coastal"));

        assertThat(slugsOf(body)).containsExactly("sanya", "xiamen");
        for (JsonNode item : body.path("items")) {
            assertThat(item.path("category").asText()).isEqualTo("coastal");
        }
    }

    @Test
    void blankCategoryParamIsTheSameAsOmittingIt() throws Exception {
        full("hangzhou", "historic");
        full("sanya", "coastal");

        assertThat(slugsOf(json(get("/api/cities?category=")))).containsExactly("hangzhou", "sanya");
    }

    @Test
    void limitCapsTheNumberOfItemsAndDefaultsToTwenty() throws Exception {
        for (int i = 0; i < 25; i++) {
            full(String.format("city-%02d", i), "nature");
        }

        assertThat(slugsOf(json(get("/api/cities?limit=3"))))
                .as("limit=3 取 slug 升序前三条")
                .containsExactly("city-00", "city-01", "city-02");
        assertThat(json(get("/api/cities")).path("items"))
                .as("不带 limit 走缺省 20 而不是全量 25").hasSize(20);
    }

    @Test
    void summaryCarriesNoInternalOrLongFormFields() throws Exception {
        full("hangzhou", "historic");

        JsonNode item = json(get("/api/cities")).path("items").get(0);

        // 键序由 CityViewKeySetTest 锁；这里锁的是「不外泄」的方向：自增主键与长文本都不该出现。
        assertThat(item.propertyNames())
                .doesNotContain("id", "description", "created_at", "updated_at",
                        "highlights", "gallery", "tips", "province", "latitude");
        assertThat(item.path("slug").asText()).isEqualTo("hangzhou");
        assertThat(item.path("name_en").asText()).isEqualTo("HANGZHOU");
    }

    @Test
    void cityWithoutCoverStillEmitsTheKeyAsNull() throws Exception {
        with("zhangjiagang", "nature", "cover_url", null);

        JsonNode item = json(get("/api/cities")).path("items").get(0);

        assertThat(item.propertyNames()).as("可空键不得因值为 null 而缺席").contains("cover_url");
        assertThat(item.path("cover_url").isNull()).isTrue();
    }

    @Test
    void badLimitIsUnprocessableWithTwoKeyErrorBody() throws Exception {
        for (String raw : List.of("0", "51", "abc")) {
            HttpResponse<String> response = get("/api/cities?limit=" + raw);

            assertThat(response.statusCode()).as("limit=%s", raw).isEqualTo(422);
            JsonNode body = MAPPER.readTree(response.body());
            assertThat(body.propertyNames()).as("错误体恰两键").containsExactly("error", "detail");
            assertThat(body.path("error").asText()).isEqualTo("INVALID_PAYLOAD");
            assertThat(body.path("detail").asText()).as("detail 带收到的原文").contains(raw);
        }
    }

    @Test
    void unknownCategoryIsUnprocessableAndNamedAsSuch() throws Exception {
        HttpResponse<String> response = get("/api/cities?category=bogus");

        assertThat(response.statusCode()).isEqualTo(422);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.propertyNames()).containsExactly("error", "detail");
        assertThat(body.path("error").asText())
                .as("分类错必须与量控错分码，否则调用方无法知道该改哪个参数")
                .isEqualTo("UNKNOWN_CATEGORY");
        assertThat(body.path("detail").asText()).contains("bogus");
    }

    @Test
    void frameworkStyleErrorBodyDoesNotLeak() throws Exception {
        HttpResponse<String> response = get("/api/cities?limit=0");

        assertThat(response.body())
                .as("不得回落到 Spring 默认错误体")
                .doesNotContain("timestamp", "\"status\"", "\"path\"", "trace", "exception");
    }

    // --------------------------------------------------------------- 详情

    @Test
    void detailCarriesParsedArraysAndTypedCoordinates() throws Exception {
        full("hangzhou", "historic");

        JsonNode detail = json(get("/api/cities/hangzhou"));

        assertThat(detail.path("highlights").isArray()).as("highlights 出数组而不是字符串").isTrue();
        assertThat(detail.path("highlights")).hasSize(2);
        assertThat(detail.path("gallery").isArray())
                .as("库内三条 URL 的 JSON 文本要变成三元素数组").isTrue();
        assertThat(detail.path("gallery")).hasSize(3);
        assertThat(detail.path("gallery").get(0).asText()).isEqualTo(CityRows.GALLERY_URLS.get(0));
        assertThat(detail.path("tips").isArray()).as("tips 出数组").isTrue();
        assertThat(detail.path("tips")).hasSize(1);
        assertThat(detail.path("latitude")).as("经纬度出数字而不是字符串")
                .isEqualTo(MAPPER.readTree("30.123456"));
        assertThat(detail.path("longitude")).isEqualTo(MAPPER.readTree("120.123456"));
        assertThat(detail.path("timezone").asText()).isEqualTo("Asia/Shanghai");
        assertThat(detail.path("best_season").asText()).isEqualTo("春季");
        assertThat(detail.path("transport_note").asText()).isEqualTo("高铁直达可换乘地铁");
        assertThat(detail.path("category").asText())
                .as("分类出的是 wire 值而不是枚举名 HISTORIC").isEqualTo("historic");
    }

    @Test
    void timestampsAreIso8601InUtc() throws Exception {
        full("hangzhou", "historic");

        JsonNode detail = json(get("/api/cities/hangzhou"));

        assertThat(detail.path("created_at").asText()).matches(ISO_INSTANT);
        assertThat(detail.path("updated_at").asText()).matches(ISO_INSTANT);
    }

    @Test
    void minimalRowStillServesADetailWithNullableKeysPresentAndArraysEmpty() throws Exception {
        minimal("zhaotong", "frontier");

        JsonNode detail = json(get("/api/cities/zhaotong"));

        for (String nullable : List.of("name_en", "summary", "province", "latitude", "longitude",
                "timezone", "description", "cover_url", "video_url", "best_season", "transport_note")) {
            assertThat(detail.propertyNames()).as("可空键 %s 必须在位", nullable).contains(nullable);
            assertThat(detail.path(nullable).isNull()).as("%s 应为 JSON null", nullable).isTrue();
        }
        for (String array : List.of("highlights", "gallery", "tips")) {
            assertThat(detail.path(array).isArray())
                    .as("%s：DDL 默认值 [] 要读成空数组而不是 null 或空串", array).isTrue();
            assertThat(detail.path(array)).as("%s 应为空数组", array).isEmpty();
        }
    }

    @Test
    void unknownAndMalformedSlugAreByteIdenticalFourOFours() throws Exception {
        full("hangzhou", "historic");

        // %20 由容器解成空格，路径变量拿到的是含空格的原文；服务层刻意不规范化，
        // 于是它与"从未存在的 slug"在库里同样未命中。两条 404 必须逐字相同，
        // 否则错误体会变成存在性探测的读数计。
        HttpResponse<String> absent = get("/api/cities/never-existed-city");
        HttpResponse<String> malformed = get("/api/cities/not%20a%20slug");

        assertThat(absent.statusCode()).isEqualTo(404);
        assertThat(malformed.statusCode()).as("格式非法不单独判 400").isEqualTo(404);
        assertThat(malformed.body()).as("同形：不区分「从未存在」与「格式非法」")
                .isEqualTo(absent.body());
        JsonNode body = MAPPER.readTree(absent.body());
        assertThat(body.propertyNames()).containsExactly("error", "detail");
        assertThat(body.path("error").asText()).isEqualTo("CITY_NOT_FOUND");
    }

    @Test
    void bothEndpointsAreReadableWithoutCredentials() throws Exception {
        full("hangzhou", "historic");

        // 公开读侧的判据是"一个凭据都不带"。安全链的 allowlist 若漏登记，这两条会 401。
        assertThat(get("/api/cities").statusCode()).isEqualTo(200);
        assertThat(get("/api/cities/hangzhou").statusCode()).isEqualTo(200);
    }

    // --------------------------------------------------------------- 夹具

    private List<String> slugsOf(JsonNode body) {
        List<String> slugs = new ArrayList<>();
        body.path("items").forEach(item -> slugs.add(item.path("slug").asText()));
        return slugs;
    }

    JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode())
                .as("夹具请求本身要成功；实际体：%s", response.body())
                .isBetween(200, 299);
        return MAPPER.readTree(response.body());
    }

    HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest
                .newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .GET()
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
