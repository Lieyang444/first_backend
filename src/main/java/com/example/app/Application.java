package com.example.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 应用入口：组件扫描覆盖 com.example.app 及其全部子包（含 task 业务包）。 */
@SpringBootApplication
public class Application {

    /** 启动装配后的应用与内嵌 web 服务（端口见 application.yml，默认 :8080）。 */
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
