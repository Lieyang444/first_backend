package com.example.app;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Scenario: 请求成功返回消息体（demo-api spec）——单元层。
 * 直接实例化控制器：行为契约不依赖 Spring 上下文，Boot 版本升级时最稳。
 */
class HelloControllerTest {

    @Test
    void hello_returnsNonEmptyMessage() {
        HelloResponse response = new HelloController().hello();
        assertThat(response.message()).isNotBlank();
    }
}
