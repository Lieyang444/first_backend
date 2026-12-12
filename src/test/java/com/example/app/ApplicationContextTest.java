package com.example.app;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** 上下文冒烟：确保 Boot 4 + webmvc starter 的装配本身成立。 */
@SpringBootTest
class ApplicationContextTest {

    @Autowired
    private Application application;

    @Test
    void contextLoads() {
        assertThat(application).isNotNull();
    }
}
