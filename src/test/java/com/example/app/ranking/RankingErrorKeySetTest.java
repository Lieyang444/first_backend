package com.example.app.ranking;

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
 * add-typed-controller-responses §7.1 —— ranking 域<b>错误体</b>的线上级键集与取值锁。
 *
 * <p><b>本类此刻就应当全绿</b>：它不是红灯探针，而是给 §7.2「把 {@code Map} 换成具名 record」设的
 * 基线——那条改动的承诺是"键集合与每个键的值一字不变"。本域的真红灯在 §2 守卫里
 * （{@code RankingApiAdvice#onFieldError}／{@code #onNotFound} 两条 {@code Map} 载荷）。
 *
 * <p><b>本类断键集、<u>不</u>断键序，而且这是实测逼出来的——不是图省事</b>：两个 handler 都写
 * {@code Map.of("error", …, "detail", …)}，而 {@code Map.of} 的迭代序带<b>每次 JVM 启动重新取的随机盐</b>，
 * 与插入序无关、也与字典序无关。实测两次 {@code mvn} 跑出相反结果（第一次三条用例都实得
 * {@code [detail, error]}，第二次都实得 {@code [error, detail]}），再用独立单文件程序连开 5 个 JVM 复核：
 * 4 次 {@code [detail, error]}、1 次 {@code [error, detail]}（OpenJDK 27.0.1.1）。<b>结论：这两个错误体
 * 在改造前从未有过稳定的字节序，"改造前 wire 快照"对它们不存在</b>——所以在 §7.2 <b>之前</b>钉任何固定序
 * 都是约五成概率的随机红灯，键序的锁定只能放到 §7.2 之后（换成 record 后由组件声明序给出
 * <b>史上第一个</b>确定序）。<b>§7.2 已落地，因此本类此刻断的是有序 {@code containsExactly}
 * （{@code error} → {@code detail}）</b>；这段实测记录不是历史装饰，它是"为什么这条断言在昨天还不能写"
 * 的唯一证据，也是将来有人想把它改回无序时的拦路石。
 * 这也说明 tasks 7.2 那句"`Map.of` 的迭代序此前无定义，属加固而非变更"不是修辞而是字面事实：不存在可保持
 * 的旧序，因此把序钉成契约 {@code Error} 的 properties 序（{@code error} → {@code detail}）不构成改 wire，
 * 反而是 delta spec {@code specs/typed-response-surface/spec.md:5} 那条「wire 逐字节不变」硬前置在这两体上
 * <b>唯一可满足的读法</b>（钉序之后才谈得上不变）。互操作性侧已核实无人依赖该序：JSON 成员序按 RFC 8259 §4
 * 不是语义，前端 {@code notice-normalize.test.ts:43}/{@code top-spots-bff.test.ts:41} 里那些串都是<b>自造
 * 输入</b>而非后端字节，后端 auth 侧比对键用 {@code Set}（{@code AuthAdminControllerTest:117}）本就无序。
 * <b>对照事实</b>：两条读接口与推荐位视图的 golden 逐字节锁之所以可能，是因为那三处当年用的是
 * {@code LinkedHashMap}（插入序确定）；只有 advice 用了 {@code Map.of}。
 *
 * <p>三条用例各测一个契约码：{@code INVALID_LIMIT}（读接口，{@code HomeController} 抛）、
 * {@code INVALID_POSITION}（管理端写入校验，走与上一条<b>同一个</b> {@code onFieldError} 分支，
 * 用来证明"恰两键"来自 advice 而非某个具体校验）、{@code SLOT_NOT_FOUND}（404，另一条分支）。
 *
 * <p><b>为什么必须新写、而不是给既有断言加一句</b>：{@code HomeRankingHttpTest:204}/{@code :320}
 * 只取 {@code path("error")} 的单键值，对"多塞一个键"和"键序变了"完全无感；而全仓此前<b>没有任何一条</b>
 * 用例断过 {@code SLOT_NOT_FOUND} 的响应体形状（{@code RecommendAdminHttpTest:117} 只断状态码 404）。
 * 也就是说 §7.2 动这两个 handler 时，既有覆盖拦不住任何键级回归，这把锁是那条改动唯一的前置条件。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "homepage.admin.api-token=test-token")
class RankingErrorKeySetTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TOKEN = "test-token";

    @LocalServerPort
    int port;

    final HttpClient client = HttpClient.newHttpClient();

    /** 读接口的越界 limit：{@code HomeController#parseLimit} 抛 {@code INVALID_LIMIT}。 */
    @Test
    void invalidLimit_servesExactlyTwoKeys() throws Exception {
        HttpResponse<String> response = send("GET", "/api/home/top-spots?limit=0", null);

        assertThat(response.statusCode()).as("limit 越界 → 422").isEqualTo(422);
        assertErrorShape(json(response), "INVALID_LIMIT");
    }

    /**
     * 管理端写入校验的 422：走的是与上一条<b>同一个</b> {@code onFieldError} 分支，
     * 所以它证明两键形状来自 advice 而不是来自某个具体校验。{@code position} 在
     * {@code RecommendAdminService#validate} 里排第一，故 {@code item_id} 无须真实存在。
     */
    @Test
    void invalidPosition_sharesTheSameTwoKeys() throws Exception {
        HttpResponse<String> response = send("POST", "/api/admin/recommend-slots", """
                {"page":"home","slot_key":"home_top_spots","item_type":"spot","item_id":1,\
                "position":21,"start_at":"2026-01-01T00:00:00Z","end_at":"2027-01-01T00:00:00Z","enabled":true}
                """.replace("\\\n", ""));

        assertThat(response.statusCode()).as("position 越界 → 422").isEqualTo(422);
        assertErrorShape(json(response), "INVALID_POSITION");
    }

    /** 管理端 404：{@code SlotNotFoundException} → {@code onNotFound}，此前零覆盖。 */
    @Test
    void slotNotFound_servesExactlyTwoKeys() throws Exception {
        HttpResponse<String> response = send("PATCH", "/api/admin/recommend-slots/999999", "{\"enabled\":false}");

        assertThat(response.statusCode()).as("不存在的推荐位 → 404").isEqualTo(404);
        assertErrorShape(json(response), "SLOT_NOT_FOUND");
    }

    /**
     * 恰两键<b>且按契约 {@code Error} 的 properties 序</b>：{@code error} → {@code detail}。
     *
     * <p>这条断言的序部分在 §7.2 之前<b>写不了</b>（改造前是 {@code Map.of}，序带随机盐，见类注实测）；
     * §7.2 换成 {@code record RankingError(String error, String detail)} 后，组件声明序就是这个响应
     * 的第一次定序，所以这里可以从 {@code containsExactlyInAnyOrder} 升成 {@code containsExactly}。
     * 用 {@code containsExactly} 而不是 {@code containsOnly}：它同时锁住"恰两个""不许有第三个"和"先后"。
     */
    private static void assertErrorShape(JsonNode body, String code) {
        assertThat(keysOf(body)).as("错误体须按契约序恰给 error、detail 两键，实得 %s", keysOf(body))
                .containsExactly("error", "detail");
        assertThat(body.path("error").asText()).as("封闭错误码").isEqualTo(code);
        assertThat(body.path("detail").asText()).as("detail 是人读说明，不得为空").isNotBlank();
    }

    private static List<String> keysOf(JsonNode node) {
        return new ArrayList<>(node.propertyNames());
    }

    private JsonNode json(HttpResponse<String> response) {
        return MAPPER.readTree(response.body());
    }

    private HttpResponse<String> send(String method, String path, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("X-Admin-Token", TOKEN);
        builder.method(method, json == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) {
            builder.header("Content-Type", "application/json");
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
