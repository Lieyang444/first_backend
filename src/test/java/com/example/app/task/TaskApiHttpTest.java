package com.example.app.task;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * change: add-task-management —— 真实 HTTP 层的任务接口测试。
 * 沿用 HelloApiHttpTest 的风格：@SpringBootTest(RANDOM_PORT) + JDK HttpClient + AssertJ，
 * 不用 Web 测试切片（Boot 4 拆分后测试注解坐标不稳，HttpClient 升级最稳）。
 * JSON 载荷一律用文本块书写，避免转义歧义。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TaskApiHttpTest {

    /** 去首尾空白后 11 个字符，满足下限 10。 */
    static final String VALID_TITLE = "整理季度复盘材料并归档";
    /** 恰好 10 个字符，用于边界。 */
    static final String TEN_CHAR_TITLE = "一二三四五六七八九十";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    int port;

    @Autowired
    TaskRepository repository;

    final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void clearTasks() {
        repository.deleteAll();
    }

    // ---------- 创建任务 ----------

    @Test
    void create_withAllFields_returns201WithSevenFieldView() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","tags":["工作","季度"],"priority":"HIGH","dueDate":"2026-12-31"}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode view = json(response.body());
        assertThat(fieldNames(view)).containsExactlyInAnyOrder(
                "taskId", "title", "tags", "priority", "dueDate", "createdAt", "updatedAt");
        assertThat(view.path("taskId").asText()).isNotBlank();
        assertThat(view.path("title").asText()).isEqualTo(VALID_TITLE);
        assertThat(textList(view.path("tags"))).containsExactly("工作", "季度");
        assertThat(view.path("priority").asText()).isEqualTo("HIGH");
        assertThat(view.path("dueDate").asText()).isEqualTo("2026-12-31");
        assertThat(view.path("createdAt").asText()).contains("T").endsWith("Z");
        assertThat(view.path("updatedAt").asText()).contains("T").endsWith("Z");
    }

    @Test
    void create_withTitleOnly_appliesDefaults() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s"}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode view = json(response.body());
        assertThat(textList(view.path("tags"))).isEmpty();
        assertThat(view.path("priority").asText()).isEqualTo("MEDIUM");
        assertThat(view.path("dueDate").isNull()).isTrue();
    }

    @Test
    void create_withPastDueDate_echoesItUnchanged() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","dueDate":"2019-01-01"}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(json(response.body()).path("dueDate").asText()).isEqualTo("2019-01-01");
    }

    @Test
    void create_normalizesTagsTrimmingDroppingBlankAndDeduplicating() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","tags":[" 工作 ","工作","","  ","私人"]}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(textList(json(response.body()).path("tags"))).containsExactly("工作", "私人");
    }

    @Test
    void create_withMoreThanTenTags_returns400AndPersistsNothing() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","tags":["1","2","3","4","5","6","7","8","9","10","11"]}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").has("tags")).isTrue();
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void create_withTooLongSingleTag_returns400AndPersistsNothing() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","tags":["%s"]}
                """.formatted(VALID_TITLE, "标".repeat(21)));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").path("tags").asText()).contains("20").contains("21");
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void create_withNonArrayTags_returns400FieldError() throws Exception {
        HttpResponse<String> stringTags = post("/api/tasks", """
                {"title":"%s","tags":"工作"}
                """.formatted(VALID_TITLE));
        HttpResponse<String> objectTags = post("/api/tasks", """
                {"title":"%s","tags":{}}
                """.formatted(VALID_TITLE));

        assertThat(stringTags.statusCode()).isEqualTo(400);
        assertThat(json(stringTags.body()).path("errors").has("tags")).isTrue();
        assertThat(objectTags.statusCode()).isEqualTo(400);
        assertThat(json(objectTags.body()).path("errors").has("tags")).isTrue();
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void create_withNonStringTagItem_returns400FieldError() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","tags":[1,2]}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").has("tags")).isTrue();
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void create_withLowercasePriority_returns400FieldError() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","priority":"high"}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").path("priority").asText()).isNotBlank();
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void create_withMalformedDueDate_returns400FieldError() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","dueDate":"2026-13-45"}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").path("dueDate").asText()).isNotBlank();
        assertThat(repository.findAll()).isEmpty();
    }

    // ---------- 标题长度下限校验 ----------

    @Test
    void create_withTitleShorterThanTen_returns400NamingLimitAndActualLength() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s"}
                """.formatted("整理季度复盘材料"));

        assertThat(response.statusCode()).isEqualTo(400);
        JsonNode errors = json(response.body()).path("errors");
        // 文案须同时给出下限 10 与当前字符数 8，前端可直接展示给用户
        assertThat(errors.path("title").asText()).contains("10").contains("8");
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void create_countsTitleLengthAfterTrimming() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s"}
                """.formatted("   短标题   "));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").path("title").asText()).contains("3");
    }

    @Test
    void create_withExactlyTenChars_returns201WithTrimmedTitle() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s"}
                """.formatted("  " + TEN_CHAR_TITLE + "  "));

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(json(response.body()).path("title").asText()).isEqualTo(TEN_CHAR_TITLE);
    }

    @Test
    void create_withMissingOrBlankTitle_returns400WithFieldError() throws Exception {
        HttpResponse<String> missing = post("/api/tasks", """
                {"tags":[]}
                """);
        assertThat(missing.statusCode()).isEqualTo(400);
        assertThat(json(missing.body()).path("errors").has("title")).isTrue();

        HttpResponse<String> blank = post("/api/tasks", """
                {"title":"%s"}
                """.formatted("     "));
        assertThat(blank.statusCode()).isEqualTo(400);
        assertThat(json(blank.body()).path("errors").has("title")).isTrue();
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void create_withTitleLongerThanTwoHundred_returns400() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s"}
                """.formatted("标".repeat(201)));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").has("title")).isTrue();
        assertThat(repository.findAll()).isEmpty();
    }

    // ---------- 读取列表（创建相关部分） ----------

    @Test
    void list_withNoTasks_returns200WithEmptyItems() throws Exception {
        HttpResponse<String> response = get("/api/tasks");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = json(response.body());
        assertThat(fieldNames(body)).containsExactly("items");
        assertThat(body.path("items")).isEmpty();
    }

    @Test
    void list_returnsCreatedTasks() throws Exception {
        post("/api/tasks", """
                {"title":"%s","tags":["工作"]}
                """.formatted(VALID_TITLE));
        post("/api/tasks", """
                {"title":"%s","tags":["私人"]}
                """.formatted(TEN_CHAR_TITLE));

        HttpResponse<String> response = get("/api/tasks");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode items = json(response.body()).path("items");
        assertThat(items).hasSize(2);
        List<String> titles = new ArrayList<>();
        items.forEach(node -> titles.add(node.path("title").asText()));
        assertThat(titles).containsExactlyInAnyOrder(VALID_TITLE, TEN_CHAR_TITLE);
    }

    // ---------- 读取详情与列表排序 ----------

    @Test
    void detail_existingTask_returns200WithFullView() throws Exception {
        JsonNode created = createTask();

        HttpResponse<String> response = get("/api/tasks/" + created.path("taskId").asText());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode view = json(response.body());
        assertThat(fieldNames(view)).containsExactlyInAnyOrder(
                "taskId", "title", "tags", "priority", "dueDate", "createdAt", "updatedAt");
        assertThat(view.path("taskId").asText()).isEqualTo(created.path("taskId").asText());
        assertThat(view.path("title").asText()).isEqualTo(VALID_TITLE);
    }

    @Test
    void list_isOrderedByUpdatedAtDescending() throws Exception {
        JsonNode first = createTask();
        JsonNode second = createTask();

        // 改动 first，让它的 updatedAt 明确成为最新，排序才可判定
        HttpResponse<String> patched = patch("/api/tasks/" + first.path("taskId").asText(),
                """
                {"priority":"HIGH"}
                """);
        assertThat(patched.statusCode()).isEqualTo(200);

        JsonNode items = json(get("/api/tasks").body()).path("items");
        assertThat(items.path(0).path("taskId").asText()).isEqualTo(first.path("taskId").asText());
        assertThat(items.path(1).path("taskId").asText()).isEqualTo(second.path("taskId").asText());
    }

    // ---------- 局部更新 ----------

    @Test
    void update_onlySubmittedField_otherFieldsKeepOriginalValues() throws Exception {
        JsonNode created = createTask();

        HttpResponse<String> response = patch("/api/tasks/" + created.path("taskId").asText(),
                """
                {"priority":"HIGH"}
                """);

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode view = json(response.body());
        assertThat(view.path("priority").asText()).isEqualTo("HIGH");
        assertThat(view.path("title").asText()).isEqualTo(VALID_TITLE);
        assertThat(textList(view.path("tags"))).containsExactly("工作", "季度");
        assertThat(view.path("dueDate").asText()).isEqualTo("2026-12-31");
    }

    @Test
    void update_explicitNullClearsOptionalFieldsOrFallsBackToDefault() throws Exception {
        JsonNode created = createTask();
        String path = "/api/tasks/" + created.path("taskId").asText();

        HttpResponse<String> clearedDueDate = patch(path, """
                {"dueDate":null}
                """);
        assertThat(clearedDueDate.statusCode()).isEqualTo(200);
        assertThat(json(clearedDueDate.body()).path("dueDate").isNull()).isTrue();

        HttpResponse<String> clearedTags = patch(path, """
                {"tags":null}
                """);
        assertThat(clearedTags.statusCode()).isEqualTo(200);
        assertThat(textList(json(clearedTags.body()).path("tags"))).isEmpty();

        HttpResponse<String> clearedPriority = patch(path, """
                {"priority":null}
                """);
        assertThat(clearedPriority.statusCode()).isEqualTo(200);
        assertThat(json(clearedPriority.body()).path("priority").asText()).isEqualTo("MEDIUM");
    }

    @Test
    void update_replacesTagsEntirelyInsteadOfAppending() throws Exception {
        JsonNode created = createTask();

        HttpResponse<String> response = patch("/api/tasks/" + created.path("taskId").asText(),
                """
                {"tags":["私人"]}
                """);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(textList(json(response.body()).path("tags"))).containsExactly("私人");
    }

    @Test
    void update_withNoUpdatableField_returns400AndKeepsOriginal() throws Exception {
        JsonNode created = createTask();

        HttpResponse<String> empty = patch("/api/tasks/" + created.path("taskId").asText(), """
                {}
                """);
        assertThat(empty.statusCode()).isEqualTo(400);
        assertThat(json(empty.body()).path("errors").has("body")).isTrue();

        HttpResponse<String> unknownOnly = patch("/api/tasks/" + created.path("taskId").asText(), """
                {"status":"DONE"}
                """);
        assertThat(unknownOnly.statusCode()).isEqualTo(400);
        assertThat(json(unknownOnly.body()).path("errors").has("body")).isTrue();

        JsonNode after = json(get("/api/tasks/" + created.path("taskId").asText()).body());
        assertThat(after.path("priority").asText()).isEqualTo("LOW");
    }

    @Test
    void update_withInvalidOptionalValue_returns400AndWritesNothing() throws Exception {
        JsonNode created = createTask();
        String path = "/api/tasks/" + created.path("taskId").asText();

        HttpResponse<String> badPriority = patch(path, """
                {"priority":"urgent"}
                """);
        assertThat(badPriority.statusCode()).isEqualTo(400);
        assertThat(json(badPriority.body()).path("errors").has("priority")).isTrue();

        HttpResponse<String> badDueDate = patch(path, """
                {"dueDate":"2026-02-30"}
                """);
        assertThat(badDueDate.statusCode()).isEqualTo(400);
        assertThat(json(badDueDate.body()).path("errors").has("dueDate")).isTrue();

        JsonNode after = json(get(path).body());
        assertThat(after.path("priority").asText()).isEqualTo("LOW");
        assertThat(after.path("dueDate").asText()).isEqualTo("2026-12-31");
    }

    @Test
    void update_validatesTitleWithTheSameRuleAsCreate() throws Exception {
        JsonNode created = createTask();

        HttpResponse<String> response = patch("/api/tasks/" + created.path("taskId").asText(),
                """
                {"title":"%s"}
                """.formatted("   短标题   "));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").path("title").asText()).contains("10").contains("3");

        JsonNode after = json(get("/api/tasks/" + created.path("taskId").asText()).body());
        assertThat(after.path("title").asText()).isEqualTo(VALID_TITLE);
    }

    @Test
    void update_refreshesUpdatedAtButKeepsCreatedAt() throws Exception {
        JsonNode created = createTask();
        String path = "/api/tasks/" + created.path("taskId").asText();
        Thread.sleep(5);

        HttpResponse<String> response = patch(path, """
                {"title":"%s"}
                """.formatted(TEN_CHAR_TITLE));

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode view = json(response.body());
        assertThat(view.path("createdAt").asText()).isEqualTo(created.path("createdAt").asText());
        assertThat(Instant.parse(view.path("updatedAt").asText()))
                .isAfter(Instant.parse(created.path("updatedAt").asText()));
    }

    // ---------- 删除 ----------

    @Test
    void delete_existingTask_returns204AndHidesItEverywhere() throws Exception {
        JsonNode created = createTask();
        String path = "/api/tasks/" + created.path("taskId").asText();

        HttpResponse<String> response = delete(path);

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.body()).isEmpty();
        assertThat(get(path).statusCode()).isEqualTo(404);
        assertThat(json(get("/api/tasks").body()).path("items")).isEmpty();
    }

    @Test
    void delete_twice_returns404() throws Exception {
        JsonNode created = createTask();
        String path = "/api/tasks/" + created.path("taskId").asText();
        assertThat(delete(path).statusCode()).isEqualTo(204);

        HttpResponse<String> second = delete(path);

        assertThat(second.statusCode()).isEqualTo(404);
        assertThat(json(second.body()).path("error").asText()).isEqualTo("任务不存在");
    }

    // ---------- 「任务不存在」一致处理策略 ----------

    @Test
    void update_missingTaskId_returns404WithOnlyErrorAndTaskId() throws Exception {
        HttpResponse<String> response = patch("/api/tasks/" + NEVER_EXISTING_ID, """
                {"priority":"HIGH"}
                """);

        assertThat(response.statusCode()).isEqualTo(404);
        JsonNode body = json(response.body());
        // 恰好两个字段，不带 timestamp/status/path 之类的框架字段
        assertThat(fieldNames(body)).containsExactlyInAnyOrder("error", "taskId");
        assertThat(body.path("error").asText()).isEqualTo("任务不存在");
        assertThat(body.path("taskId").asText()).isEqualTo(NEVER_EXISTING_ID);
        assertThat(response.body()).doesNotContain("timestamp");
    }

    @Test
    void notFound_isIdenticalAcrossGetPatchAndDelete() throws Exception {
        HttpResponse<String> got = get("/api/tasks/" + NEVER_EXISTING_ID);
        HttpResponse<String> patched = patch("/api/tasks/" + NEVER_EXISTING_ID, """
                {"priority":"HIGH"}
                """);
        HttpResponse<String> deleted = delete("/api/tasks/" + NEVER_EXISTING_ID);

        assertThat(got.statusCode()).isEqualTo(404);
        assertThat(patched.statusCode()).isEqualTo(404);
        assertThat(deleted.statusCode()).isEqualTo(404);
        for (HttpResponse<String> response : List.of(got, patched, deleted)) {
            JsonNode body = json(response.body());
            assertThat(fieldNames(body)).containsExactlyInAnyOrder("error", "taskId");
            assertThat(body.path("error").asText()).isEqualTo("任务不存在");
            assertThat(body.path("taskId").asText()).isEqualTo(NEVER_EXISTING_ID);
        }
    }

    @Test
    void malformedTaskIdIsTreatedExactlyLikeMissing() throws Exception {
        for (String id : List.of("not-a-uuid", "1", "任务")) {
            HttpResponse<String> response = patch("/api/tasks/" + URLEncoder.encode(id, StandardCharsets.UTF_8),
                    """
                    {"priority":"HIGH"}
                    """);

            assertThat(response.statusCode()).isEqualTo(404);
            JsonNode body = json(response.body());
            assertThat(fieldNames(body)).containsExactlyInAnyOrder("error", "taskId");
            assertThat(body.path("taskId").asText()).isEqualTo(id);
        }
    }

    @Test
    void deletedTaskIsIndistinguishableFromNeverExisting() throws Exception {
        JsonNode created = createTask();
        String deletedPath = "/api/tasks/" + created.path("taskId").asText();
        assertThat(delete(deletedPath).statusCode()).isEqualTo(204);

        JsonNode deletedBody = json(get(deletedPath).body());
        JsonNode missingBody = json(get("/api/tasks/" + NEVER_EXISTING_ID).body());

        assertThat(fieldNames(deletedBody)).containsExactlyInAnyOrder(fieldNames(missingBody).toArray(String[]::new));
        assertThat(deletedBody.path("error").asText()).isEqualTo(missingBody.path("error").asText());
    }

    @Test
    void existenceIsJudgedBeforeFieldValidation() throws Exception {
        HttpResponse<String> invalidTitle = patch("/api/tasks/" + NEVER_EXISTING_ID, """
                {"title":"短标题"}
                """);
        assertThat(invalidTitle.statusCode()).isEqualTo(404);

        HttpResponse<String> emptyBody = patch("/api/tasks/" + NEVER_EXISTING_ID, """
                {}
                """);
        assertThat(emptyBody.statusCode()).isEqualTo(404);
    }

    // ---------- 修订补齐（spec 度量口径 / 回显上限 / 白名单 / 归一化后计数） ----------

    @Test
    void notFound_echoesAtMostSixtyFourCodePointsOfTaskId() throws Exception {
        HttpResponse<String> response = get("/api/tasks/" + "x".repeat(300));

        assertThat(response.statusCode()).isEqualTo(404);
        JsonNode view = json(response.body());
        assertThat(view.path("taskId").asText()).isEqualTo("x".repeat(64));
        assertThat(response.body().length()).isLessThan(200);
    }

    @Test
    void update_unparsableBodyOnMissingTask_stillReturns400BodyError() throws Exception {
        // 反序列化早于存在性判定：spec 已把「存在性优先」限定为可解析的 JSON 对象
        HttpResponse<String> response = patch("/api/tasks/" + NEVER_EXISTING_ID, "{\"title\":\"短标题\"");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").has("body")).isTrue();
    }

    @Test
    void create_timestampsMatchPatchedIsoInstantFormat() throws Exception {
        JsonNode view = createTask();

        String pattern = "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{3}|\\.\\d{6})?Z$";
        assertThat(view.path("createdAt").asText()).matches(pattern);
        assertThat(view.path("updatedAt").asText()).matches(pattern);
        assertThat(view.path("updatedAt").asText()).isEqualTo(view.path("createdAt").asText());
    }

    @Test
    void create_ignoresReservedAndUnknownFields() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","taskId":"fixed-id","createdAt":"2020-01-01T00:00:00Z",\
                "status":"DONE","ownerId":"alice","version":7}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode view = json(response.body());
        assertThat(view.path("taskId").asText()).isNotEqualTo("fixed-id").hasSize(36);
        assertThat(view.path("status").isMissingNode()).isTrue();
        assertThat(view.path("ownerId").isMissingNode()).isTrue();
        assertThat(Instant.parse(view.path("createdAt").asText())).isAfter(Instant.parse("2020-01-01T00:00:00Z"));
    }

    @Test
    void create_withElevenTagsDeduplicatingToTwo_returns201() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","tags":["工作"," 工作 ","工作","","私人","私人","工作",\
                " 私人 ","工作","","私人","工作","私人"]}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(textList(json(response.body()).path("tags"))).containsExactly("工作", "私人");
    }

    @Test
    void create_withControlCharacterInTag_returns400FieldError() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","tags":["工作\\n季度"]}
                """.formatted(VALID_TITLE));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("errors").has("tags")).isTrue();
    }

    // ---------- 辅助 ----------

    /** 一个从未存在的 taskId，用于比对三种成因的不可区分性。 */
    private static final String NEVER_EXISTING_ID = "0f0f0f0f-0000-4000-8000-000000000000";

    /** 建一个字段齐全的任务（tags 两项、priority LOW、dueDate 2026-12-31）并返回其视图。 */
    JsonNode createTask() throws Exception {
        HttpResponse<String> response = post("/api/tasks", """
                {"title":"%s","tags":["工作","季度"],"priority":"LOW","dueDate":"2026-12-31"}
                """.formatted(VALID_TITLE));
        assertThat(response.statusCode()).isEqualTo(201);
        return json(response.body());
    }

    HttpResponse<String> patch(String path, String body) throws Exception {
        return send("PATCH", path, body);
    }

    HttpResponse<String> delete(String path) throws Exception {
        return send("DELETE", path, null);
    }

    HttpResponse<String> get(String path) throws Exception {
        return send("GET", path, null);
    }

    HttpResponse<String> post(String path, String body) throws Exception {
        return send("POST", path, body);
    }

    /** 全部真实 HTTP 请求的统一出口：方法 + 路径 + 可选 JSON 文本体（UTF-8），body 为 null 时不发体。 */
    HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json;charset=UTF-8")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    static JsonNode json(String body) throws Exception {
        return MAPPER.readTree(body);
    }

    static List<String> textList(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    static List<String> fieldNames(JsonNode node) {
        return new ArrayList<>(node.propertyNames());
    }
}
