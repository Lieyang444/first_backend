package com.example.app.task;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * add-typed-controller-responses §7.1 —— task 域<b>错误体</b>的线上级键集与取值锁，与
 * {@code RankingErrorKeySetTest} 同一条性质（含同一条"改造前不能断键序"的实测裁决，证据在那边的类注；
 * §7.2 落地后本类与那边都<b>已升为有序断言</b>，见第三段末）。
 *
 * <p><b>本类此刻应全绿</b>（tasks 7.1 要求它是 §7.2 的基线，而本域真红灯是 §2 守卫里
 * {@code TaskApiAdvice} 的三条 {@code Map} 载荷）。但要如实登记：原文预测"键集与键序现状即如此"，
 * 实测<b>键集、取值、64 码点截断现状即如此；键序则根本没有"现状"可言</b>——见第三段。
 *
 * <p><b>出处</b>：404 的<b>键集合与取值</b>抄 {@code openspec/specs/task/spec.md:230}，那句把响应体写成
 * 字面量 {@code {"error":"任务不存在","taskId":"<回显值>"}}；同句还规定回显<b>截断至最多 64 个码点</b>
 * （Scenario「超长 id 的回显被截断」{@code :247}）。400 的外壳抄该 spec 各 Scenario 反复写出的
 * {@code {errors:{字段:文案}}} 形状。本类不复述规格表格，只引用。
 *
 * <p><b>本类断键集、<u>不</u>断键序，且这是实测逼出来的</b>：{@link TaskApiAdvice#onNotFound} 用
 * {@code Map.of("error", …, "taskId", …)}，而 {@code Map.of} 的迭代序带每次 JVM 启动重取的随机盐，
 * 实测同一份代码两次 {@code mvn} 跑出相反结果、独立程序连开 5 个 JVM 出现 4:1 的两种序（OpenJDK 27.0.1.1）。
 * 所以 404 体在改造前<b>从未有过稳定字节序</b>，钉任何固定序都是约五成概率的随机红灯；序的锁定交给 §7.2
 * 的 record 组件序（那是它们的第一个确定序，且取 spec 字面量 {@code error} → {@code taskId} 不构成
 * 改 wire——无旧序可保持）。spec 那句字面量定的是<b>成员集合与取值</b>，成员序按 RFC 8259 §4 不是语义。
 * <b>§7.2 已把 {@code onNotFound} 换成 {@code record TaskGone(String error, String taskId)}，
 * 因此下面的 404 用例此刻断的是有序 {@code containsExactly("error", "taskId")}。</b>400 那条不受影响：
 * 外壳只有 {@code errors} 一键、内层至多一键，单键的 {@code Map.of} 本来就没有序可言，改造前后都是确定序。
 *
 * <p><b>与既有覆盖的分工，含一条"本类价值比预想小"的如实收窄</b>：字段级 400 的十几条
 * （{@code :112}~{@code :234}）全部只 {@code path("errors").has(字段)}，对"外壳多一个键"与
 * "一次报两个字段"都无感，所以 {@link #fieldError_servesOneKeyEnvelopeCarryingAtMostOneField()} 是
 * 净新增；{@code onUnreadableBody} 那条既有覆盖只有 {@code :366} 的单键 {@code has("body")}，外壳从未断过，
 * {@link #unreadableBody_usesTheSameEnvelopeWithBodyAsTheOnlyField()} 也是净新增。但 404 那条在与
 * {@code :471}（{@code containsExactlyInAnyOrder("error","taskId")}）＋{@code :546}（64 码点回显）
 * 合并比对后，<b>净新增只剩"两键恰等与截断同处一役"这一层组合</b>——本类原设想的"补 404 键序"随上面的
 * 裁决一起作废。这是可接受的：404 的键序锁本就该等确定序存在之后再钉——§7.2 之后它已经钉上，
 * 而 {@code :471} 那条仍是无序比对，所以这把序锁是<b>新锁不是重复锁</b>，且它是全仓唯一能检出
 * "有人把 {@code TaskGone} 的组件声明序调换"这条突变的用例。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TaskErrorKeySetTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    int port;

    final HttpClient client = HttpClient.newHttpClient();

    /** 400：外壳恰 {@code errors} 一键，内层至多一键（规则首个非法字段即抛）。 */
    @Test
    void fieldError_servesOneKeyEnvelopeCarryingAtMostOneField() throws Exception {
        HttpResponse<String> response = send("POST", "/api/tasks", "{\"title\":\"短\",\"priority\":\"HIGH\"}");

        assertThat(response.statusCode()).as("title 不足 10 码点 → 400").isEqualTo(400);
        JsonNode body = json(response);
        assertThat(keysOf(body)).as("外壳恰一键，实得 %s", keysOf(body)).containsExactly("errors");
        JsonNode errors = body.path("errors");
        assertThat(keysOf(errors)).as("一次只报首个非法字段，实得 %s", keysOf(errors)).containsExactly("title");
        assertThat(errors.path("title").asText()).as("中文文案非空").isNotBlank();
    }

    /**
     * 400 的另一条来源（请求体不可解析）与字段级校验共用同一外壳，字段名归到 {@code body}。
     * 这一条同时是 §7.2 的第三条 handler（{@code onUnreadableBody}）的基线。
     */
    @Test
    void unreadableBody_usesTheSameEnvelopeWithBodyAsTheOnlyField() throws Exception {
        HttpResponse<String> response = send("POST", "/api/tasks", "{这不是 JSON");

        assertThat(response.statusCode()).as("不可解析的请求体 → 400").isEqualTo(400);
        JsonNode body = json(response);
        assertThat(keysOf(body)).as("外壳恰一键").containsExactly("errors");
        assertThat(keysOf(body.path("errors"))).containsExactly("body");
    }

    /**
     * 404：恰两键<b>且按 spec 字面量序</b>（{@code error} → {@code taskId}）＋回显截断到 64 码点，
     * 且不得混入框架默认字段。把"键集"与"截断"合在同一条用例上是刻意的：§7.2 之后回显值来自 record
     * 组件，这一条要同时证住两件事——组件声明序被调换、或截断被挪进 {@code TaskGone} 而改掉上限，都红在这里。
     * 序的部分 §7.2 之前写不了（{@code Map.of} 带随机盐，见类注实测），现在是可写且必须写。
     */
    @Test
    void notFound_servesTwoKeysAndEchoesSixtyFourCodePoints() throws Exception {
        HttpResponse<String> response = send("GET", "/api/tasks/" + "x".repeat(300), null);

        assertThat(response.statusCode()).as("id 超 64 码点仍走 404，不做格式预校验").isEqualTo(404);
        JsonNode body = json(response);
        assertThat(keysOf(body)).as("须按 spec 字面量序恰给 error、taskId 两键，实得 %s", keysOf(body))
                .containsExactly("error", "taskId");
        assertThat(body.path("error").asText()).isEqualTo("任务不存在");
        assertThat(body.path("taskId").asText()).as("回显截断到 64 个码点").isEqualTo("x".repeat(64));
        assertThat(response.body()).as("不得混入框架默认字段").doesNotContain("timestamp", "\"status\"", "\"path\"");
    }

    private static List<String> keysOf(JsonNode node) {
        return new ArrayList<>(node.propertyNames());
    }

    private JsonNode json(HttpResponse<String> response) {
        return MAPPER.readTree(response.body());
    }

    private HttpResponse<String> send(String method, String path, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        builder.method(method, json == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) {
            builder.header("Content-Type", "application/json");
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
