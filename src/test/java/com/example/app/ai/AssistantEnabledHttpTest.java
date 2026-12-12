package com.example.app.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * change: add-spring-ai —— Scenario「启用时返回模型应答」。
 * 以 @MockitoBean 注册 ChatClient.Builder（缺省 chat=none 时容器内本无此 bean），
 * 深度桩接住 prompt().user().call().content() 链，模型调用不进 CI（B6 红线）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AssistantEnabledHttpTest {

    @LocalServerPort
    private int port;

    /** 存在性 mock：AssistantService 以 ChatModel 判启用，无需桩行为。 */
    @MockitoBean
    private ChatModel chatModel;

    @MockitoBean
    private ChatClient.Builder builder;

    @Test
    void assistantEnabled_returns200WithModelReply() throws Exception {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        given(builder.build()).willReturn(chatClient);
        given(chatClient.prompt().user(anyString()).call().content()).willReturn("pong-from-model");

        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/assistant/ping")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"reply\"").contains("pong-from-model");
    }
}
