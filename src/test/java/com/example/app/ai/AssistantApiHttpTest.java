package com.example.app.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * change: add-spring-ai —— Scenario「未启用时明确降级」。
 * 缺省 spring.ai.model.chat=none（TECH_SELECTION B6：CI 禁触网），上下文必须照常启动
 * 并对 /api/assistant/ping 返回 503 + {error:"助手未启用"}，与 404、200 三态可区分。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AssistantApiHttpTest {

    @LocalServerPort
    private int port;

    @Test
    void assistantDisabled_returns503WithDistinguishableError() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/assistant/ping")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body())
                .contains("\"error\"")
                .contains("助手未启用");
    }
}
