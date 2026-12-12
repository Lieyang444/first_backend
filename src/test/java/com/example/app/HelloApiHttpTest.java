package com.example.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Scenario: 请求成功返回消息体（demo-api spec）——真实 HTTP 层。
 * 用 JDK HttpClient 而非 Web 测试切片：不依赖 Boot 4 拆分后的测试注解坐标，升级最稳。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HelloApiHttpTest {

    @LocalServerPort
    private int port;

    @Test
    void getApiHello_returns200WithMessageJson() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/hello")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .startsWith("application/json");
        assertThat(response.body())
                .contains("\"message\"")
                .contains("Hello from Spring Boot 4.2 backend");
    }
}
