package com.example.app.task;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
 * add-typed-controller-responses §4.1 —— 任务<b>响应视图</b>的线上级键集锁，覆盖四个出参端点。
 *
 * <p><b>锁的出处不是实现</b>：七键清单抄自 {@code openspec/specs/task/spec.md} 第 10 行起的
 * 「任务数据模型」属性总表（该表在 spec 里同时被声明为"响应视图与请求体的唯一字段清单"），顺序取
 * 表内行序，与今天 {@code Task} record 的组件序一致。刻意<b>不</b>引用 {@code TaskViews} 里的任何常量
 * 来生成期望值：让被测类型自己定义"它应该有哪些键"是自我论证，实现删一个键期望值跟着删一个键，
 * 锁当场归零。规格里另有可空性列（{@code dueDate} 可为 null、其余六键不可），那是唯一权威，本类
 * 只引用不复述成第二份表格——见 {@link #omittedDueDateStaysPresentAsJsonNull()}。
 *
 * <p><b>为什么这四条此刻应当是绿的</b>：与 §3.1 同理，这是一把"改型后线上不变"的报警器，本域的真
 * 正红灯在 §2 守卫里（{@code TaskController} 的 4 条 handler 违规）。tasks 4.1 原文预测的红灯机制是
 * "引用尚不存在的 {@code TaskViews} 导致编译失败"——本类刻意不走那条路，两个理由：一是上面写的自我论证
 * 问题，二是模块级编译失败会连带冻住 §1 的 golden 锁与 §2 守卫，改造中途无法核对"别的域没被我碰坏"。
 * 本锁的"有牙齿"证明放在 §4.3 的突变（把 {@code TaskView.priority} 改回领域枚举），那条必然打红守卫。
 *
 * <p><b>与既有 {@code TaskApiHttpTest} 的分工</b>：那个类在 {@code :61} 用
 * {@code containsExactlyInAnyOrder} 断七键——<b>无序</b>且只在 create 一处断全集。本类断<b>有序</b>
 * 七键（键序是对外承诺的一部分，同 §1 的字节锁主张），并把它铺到四个出参端点：今天
 * {@code list}/{@code detail}/{@code update} 三处根本没有全集断言，往视图里加字段只有 create 会红。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TaskViewKeySetTest {

    /** 规格「任务数据模型」的七行，顺序即线上级序。 */
    private static final List<String> SEVEN_KEYS =
            List.of("taskId", "title", "tags", "priority", "dueDate", "createdAt", "updatedAt");

    /** 去首尾空白后 11 个字符，过 {@code title} 的 10 码点下限。 */
    private static final String TITLE = "整理季度复盘材料并归档";
    private static final String OTHER_TITLE = "换个标题也要够十个字符";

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

    @Test
    void createBodyIsExactlySevenOrderedKeys() throws Exception {
        JsonNode view = json(send("POST", "/api/tasks", fullPayload("HIGH")));

        assertSevenKeys(view, "POST /api/tasks");
    }

    @Test
    void listItemsCarryTheSameSevenOrderedKeys() throws Exception {
        send("POST", "/api/tasks", fullPayload("LOW"));
        send("POST", "/api/tasks", fullPayload("HIGH"));

        JsonNode body = json(send("GET", "/api/tasks", null));
        assertThat(keysOf(body)).as("列表外壳只许有 items 一个键").containsExactly("items");
        assertThat(body.path("items")).as("两条任务都进列表").hasSize(2);
        for (JsonNode item : body.path("items")) {
            assertSevenKeys(item, "GET /api/tasks 的 items 元素");
        }
    }

    @Test
    void detailBodyIsExactlySevenOrderedKeys() throws Exception {
        String taskId = json(send("POST", "/api/tasks", fullPayload("MEDIUM"))).path("taskId").asText();

        JsonNode view = json(send("GET", "/api/tasks/" + taskId, null));

        assertSevenKeys(view, "GET /api/tasks/{taskId}");
    }

    @Test
    void patchBodyIsExactlySevenOrderedKeys() throws Exception {
        String taskId = json(send("POST", "/api/tasks", fullPayload("HIGH"))).path("taskId").asText();

        JsonNode view = json(send("PATCH", "/api/tasks/" + taskId,
                "{\"title\":\"%s\"}".formatted(OTHER_TITLE)));

        assertSevenKeys(view, "PATCH /api/tasks/{taskId}");
    }

    /**
     * 省略 {@code dueDate} 时，该键仍须<b>出现在体里且值为 JSON null</b>。规格可空列写的是
     * "可为 null"而不是"可省略"，两者对客户端是不同契约：前者可以无条件读七个键，后者要先判存在性。
     * 这也是本类对 §4.2 最灵敏的一条——新类型若图省事挂 {@code @JsonInclude(NON_NULL)}，键集立刻
     * 从七变六，本条与 {@link #createBodyIsExactlySevenOrderedKeys()} 一起红。
     */
    @Test
    void omittedDueDateStaysPresentAsJsonNull() throws Exception {
        JsonNode view = json(send("POST", "/api/tasks",
                "{\"title\":\"%s\"}".formatted(TITLE)));

        assertThat(keysOf(view)).as("省略 dueDate 也不得少键").containsExactlyElementsOf(SEVEN_KEYS);
        assertThat(view.path("dueDate").isNull()).as("dueDate 须是 JSON null 而不是缺席").isTrue();
        assertThat(view.path("priority").asText()).as("priority 缺省 MEDIUM").isEqualTo("MEDIUM");
        assertThat(view.path("tags")).as("tags 缺省空数组而不是 null").isEmpty();
    }

    /**
     * 取值域断言：三个合法值上线后都是<b>大写枚举名</b>。今天由 {@code TaskPriority} 的枚举名序列化
     * 得来，§4.2 把组件改成 {@code String} 后，这条守的是"映射点必须继续吐大写名"——如果
     * {@code TaskViews.from} 写成 {@code name().toLowerCase()}，wire 变成 {@code high}，本条红。
     */
    @Test
    void priorityWireIsTheUppercaseEnumNameForAllThreeValues() throws Exception {
        for (String priority : List.of("LOW", "MEDIUM", "HIGH")) {
            JsonNode view = json(send("POST", "/api/tasks", fullPayload(priority)));
            assertThat(view.path("priority").asText()).isEqualTo(priority);
        }
    }

    // ---------- 夹具 ----------

    private static String fullPayload(String priority) {
        return """
                {"title":"%s","tags":["工作","季度"],"priority":"%s","dueDate":"2026-12-31"}
                """.formatted(TITLE, priority).trim();
    }

    private void assertSevenKeys(JsonNode view, String where) {
        assertThat(keysOf(view)).as("%s 的键集与键序", where).containsExactlyElementsOf(SEVEN_KEYS);
        assertThat(SEVEN_KEYS.stream().allMatch(view::has)).as("%s 七键齐全", where).isTrue();
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (body == null) {
            builder.GET();
        } else {
            builder.header("Content-Type", "application/json").method(method,
                    HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode())
                .as("夹具请求本身要成功，否则键集断言会在错误体上判红；实际体：%s", response.body())
                .isBetween(200, 299);
        return MAPPER.readTree(response.body());
    }

    /** Jackson 3 的取键方法是 {@code propertyNames()}（{@code TaskApiHttpTest:654} 同源），键序即文档序。 */
    private static List<String> keysOf(JsonNode node) {
        return new ArrayList<>(node.propertyNames());
    }
}
