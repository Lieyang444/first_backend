package com.example.app.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * add-typed-controller-responses §3.1 —— {@code GET /api/assistant/ping} 两个分支的<b>线上级键集</b>锁。
 *
 * <p><b>它锁的是什么</b>：本变更把 {@code ping()} 的返回类型从 {@code ResponseEntity<Map<String,String>>}
 * 换成 {@code AssistantReply}，改的是"类型从哪来"，不是"线上长什么样"。键集是这件事唯一可机器核对的
 * 面：换型后多一个键、少一个键、键名换大小写，都在这条上立刻红，而且红的是<b>期望</b>而不是实现。
 *
 * <p><b>与既有两个 ai 用例的分工</b>：{@code AssistantApiHttpTest} 锁 503 态、
 * {@code AssistantEnabledHttpTest} 锁 200 态，两者都用 {@code contains("\"error\"")} 这类<b>包含</b>式
 * 断言。包含式断言对"多塞一个键"完全无感——今天往 503 体里加一个 {@code "hint"} 键，那两条照样全绿。
 * 本类用有序全集断言补这个洞：两个分支各断"键集恰为单元素"，任何增删都红。既有两条继续管状态码。
 *
 * <p><b>本 task 的红灯形态如实说明</b>：按 tasks 3.1 原文，这两条键集断言在<b>改造前就应当是绿的</b>
 * （现状是 {@code Map.of} 单键）。它是报警器，不是红灯探针——本域的红灯在 §2 守卫里
 * （{@code AssistantController#ping} 那条 {@code Map} 违规）。把一条此刻已绿的锁先固定下来的理由是
 * §3.2 改型后它必须仍绿：改型的正确判据是"线上不变"，而改造前写下的期望值是"线上不变"唯一可信的凭证；
 * 改完再写期望值等于让实现自己出题。
 *
 * <p>夹具形态照 {@code CacheAndAlertTest}：外层类不带 {@code @SpringBootTest}，两个分支各是自己的
 * {@code @Nested @SpringBootTest}，因为启用分支的 {@code @MockitoBean} 会换掉上下文缓存键，挂在共享外层
 * 会让禁用分支也用上替身（那是个假绿：缺省态 503 就再也测不到了）。
 *
 * <p>JSON 一律从 {@code tools.jackson} 导入（本仓是 Jackson 3）。这不是风格问题而是实测踩出来的：写手
 * 顺手写成 {@code com.fasterxml.jackson.databind.JsonNode} 时 {@code fieldNames()} 编译过、跑得通、
 * 本类两例照样绿，两个半包在"取键"这件事上是<b>不同 API</b>（Jackson 3 叫 {@code propertyNames()}，
 * 见 {@code TaskApiHttpTest.fieldNames}），所以错导入不会留下任何报警器。{@code AuthDtos} 类注记录的
 * 是同一个坑把命名策略静默吃掉的那次。
 */
class AssistantPingKeySetTest {

    /** 缺省配置（{@code spring.ai.model.chat=none}）下 503 体键集恰为 {@code {error}}，值逐字相等。 */
    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
    class Disabled {

        @LocalServerPort
        int port;

        @Test
        void disabledBodyIsExactlyError() throws Exception {
            HttpResponse<String> response = get(port);

            assertThat(response.statusCode()).isEqualTo(503);
            JsonNode body = new ObjectMapper().readTree(response.body());
            assertThat(keysOf(body)).as("503 体只许有 error 一个键，实得原文 %s", response.body())
                    .containsExactly("error");
            assertThat(body.path("error").asText()).isEqualTo("助手未启用");
        }
    }

    /** 启用分支：注入 {@code AssistantService} 替身给 {@code Optional.of("ok")}，200 体键集恰为 {@code {reply}}。 */
    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
    class Enabled {

        @LocalServerPort
        int port;

        @MockitoBean
        AssistantService service;

        @Test
        void enabledBodyIsExactlyReply() throws Exception {
            given(service.ping()).willReturn(Optional.of("ok"));

            HttpResponse<String> response = get(port);

            assertThat(response.statusCode()).isEqualTo(200);
            JsonNode body = new ObjectMapper().readTree(response.body());
            assertThat(keysOf(body)).as("200 体只许有 reply 一个键，实得原文 %s", response.body())
                    .containsExactly("reply");
            assertThat(body.path("reply").asText()).isEqualTo("ok");
        }
    }

    private static HttpResponse<String> get(int port) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/assistant/ping")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /**
     * 键的<b>出现序</b>，不是排序后的集合：用 {@code containsExactly} 而非 {@code containsOnly}。后者对键序
     * 无感，而"键序是对外承诺的一部分"是本变更贯穿始终的主张（§1 的字节锁、§6 的十键有序断言同理）。
     * 这里单键看不出序，但判据形态要与多键场景一致，免得日后加键时静默降回无序断言。
     */
    private static List<String> keysOf(JsonNode body) {
        return new ArrayList<>(body.propertyNames());
    }
}
